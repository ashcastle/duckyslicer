from __future__ import annotations

import json
import io
from contextlib import redirect_stdout
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from tools import prepare_slicer_runtime as runtime


class EngineInputsTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.native = self.root / "native/slicer-runtime"
        (self.native / "overlay").mkdir(parents=True)
        (self.root / ".gitmodules").write_text("pinned submodule")
        (self.native / "build.sh").write_text("build")
        (self.native / "runtime.patch").write_text("patch")
        (self.native / "overlay/engine.cpp").write_text("engine")
        (self.native / "versions.env").write_text(
            "ANDROID_NDK_VERSION=28.2.13676358\n"
            "ANDROID_SLICER_RUNTIME_COMMIT=runtime\nSLICER_ENGINE_COMMIT=engine\n"
        )
        self.ndk = self.root / "ndk"
        self.ndk.mkdir()
        (self.ndk / "source.properties").write_text("Pkg.Revision = 28.2.13676358\n")

    @staticmethod
    def git(*args: object) -> str:
        if "status" in args:
            return ""
        return "engine" if str(args[2]).endswith("orcaslicer") else "runtime"

    def fingerprint(self) -> str:
        with patch.object(runtime, "captured", side_effect=self.git):
            return runtime.input_fingerprint(self.root, self.ndk)

    def test_ui_change_does_not_invalidate_engine(self) -> None:
        before = self.fingerprint()
        (self.root / "Screen.kt").write_text("changed UI")
        self.assertEqual(before, self.fingerprint())

    def test_new_patch_and_overlay_change_invalidate_engine(self) -> None:
        before = self.fingerprint()
        (self.native / "engine-new.patch").write_text("new engine patch")
        patched = self.fingerprint()
        self.assertNotEqual(before, patched)
        (self.native / "overlay/engine.cpp").write_text("changed engine")
        self.assertNotEqual(patched, self.fingerprint())

    def test_wrong_ndk_is_rejected(self) -> None:
        (self.ndk / "source.properties").write_text("Pkg.Revision = 26.1\n")
        with self.assertRaisesRegex(ValueError, "NDK"):
            self.fingerprint()

    def test_unexported_upstream_edit_is_rejected(self) -> None:
        def dirty(*args: object) -> str:
            return " M engine.cpp" if "status" in args else self.git(*args)
        with patch.object(runtime, "captured", side_effect=dirty):
            with self.assertRaisesRegex(ValueError, "Export upstream edits"):
                runtime.input_fingerprint(self.root, self.ndk)


class RuntimeCacheTest(unittest.TestCase):
    def setUp(self) -> None:
        output = redirect_stdout(io.StringIO())
        output.__enter__()
        self.addCleanup(output.__exit__, None, None, None)
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.ndk = self.root / "ndk"
        self.full = self.root / "build/native-slicer/output/arm64-v8a" / runtime.LIBRARY
        self.light = self.root / "build/native-slicer/light/arm64-v8a" / runtime.LIBRARY
        self.fingerprint = "first-inputs"
        self.binary = b"compiled-engine-one"
        self.builds = 0
        self.fail_build = False
        self.patches = [
            patch.object(runtime, "input_fingerprint", side_effect=lambda *_: self.fingerprint),
            patch.object(runtime, "tool_directory", return_value=self.ndk / "bin"),
            patch.object(runtime, "validate_elf", side_effect=lambda p, *_a, **_k: runtime.sha256(p)[:16]),
            patch.object(runtime, "captured", return_value="unchanged JNI exports"),
            patch.object(runtime, "observed_vendored_directories", return_value=runtime.expected_vendored_directories()),
            patch.object(runtime.subprocess, "run", side_effect=self.command),
        ]
        for item in self.patches:
            item.start()
            self.addCleanup(item.stop)

    def command(self, command: list[str], **_kwargs: object) -> None:
        if command[0].endswith("build.sh"):
            self.builds += 1
            if self.fail_build:
                raise subprocess.CalledProcessError(1, command)
            self.full.parent.mkdir(parents=True, exist_ok=True)
            self.full.write_bytes(self.binary)
        else:
            self.assertIn("--strip-debug", command)
            Path(command[command.index("-o") + 1]).write_bytes(self.full.read_bytes())

    def test_repeated_prepare_and_lost_light_copy_reuse_engine(self) -> None:
        first = runtime.prepare(self.root, self.ndk)
        self.assertEqual(first, runtime.prepare(self.root, self.ndk))
        self.light.unlink()
        runtime.prepare(self.root, self.ndk)
        self.assertEqual(1, self.builds)

    def test_changed_engine_inputs_rebuild_and_keep_old_symbols(self) -> None:
        first = runtime.prepare(self.root, self.ndk)
        old_symbols = self.root / first["symbols"]
        self.fingerprint = "changed-inputs"
        self.binary = b"compiled-engine-two"
        second = runtime.prepare(self.root, self.ndk)
        self.assertEqual(2, self.builds)
        self.assertEqual(b"compiled-engine-one", old_symbols.read_bytes())
        self.assertNotEqual(first["buildId"], second["buildId"])
        self.assertEqual(self.full.stat().st_ino, (self.root / second["symbols"]).stat().st_ino)

    def test_missing_manifest_does_not_silently_trust_existing_binary(self) -> None:
        self.full.parent.mkdir(parents=True)
        self.full.write_bytes(b"unknown engine")
        runtime.prepare(self.root, self.ndk)
        self.assertEqual(1, self.builds)
        self.assertEqual(self.binary, self.full.read_bytes())

    def test_failed_rebuild_preserves_previous_full_debug_information(self) -> None:
        first = runtime.prepare(self.root, self.ndk)
        self.fingerprint = "changed-inputs"
        self.fail_build = True
        with self.assertRaises(subprocess.CalledProcessError):
            runtime.prepare(self.root, self.ndk)
        self.assertEqual(self.binary, (self.root / first["symbols"]).read_bytes())

    def test_corrupt_binary_is_not_accepted_as_a_cache_hit(self) -> None:
        runtime.prepare(self.root, self.ndk)
        # Simulate replacement rather than modifying the archived hard link.
        replacement = self.full.with_suffix(".replacement")
        replacement.write_bytes(b"unverified replacement")
        replacement.replace(self.full)
        runtime.prepare(self.root, self.ndk)
        self.assertEqual(2, self.builds)

    def test_invalid_elf_is_rebuilt_without_losing_old_symbol_archive(self) -> None:
        first = runtime.prepare(self.root, self.ndk)
        replacement = self.full.with_suffix(".replacement")
        replacement.write_bytes(b"not ELF")
        replacement.replace(self.full)
        def validate(path: Path, *_args: object, **_kwargs: object) -> str:
            if path.read_bytes() == b"not ELF":
                raise ValueError("invalid ELF")
            return runtime.sha256(path)[:16]
        with patch.object(runtime, "validate_elf", side_effect=validate):
            runtime.prepare(self.root, self.ndk)
        self.assertEqual(2, self.builds)
        self.assertEqual(self.binary, (self.root / first["symbols"]).read_bytes())

    def test_release_import_rejects_changed_apk(self) -> None:
        apk = self.root / "release.apk"
        apk.write_bytes(b"tampered")
        metadata = self.root / "release.json"
        metadata.write_text(json.dumps({"unsignedAsset": apk.name, "unsignedSha256": "wrong"}))
        with self.assertRaisesRegex(ValueError, "checksum mismatch"):
            runtime.validate_release_import(self.root, metadata, self.full, self.ndk)

    def test_native_notices_reuse_verified_observations_without_object_files(self) -> None:
        runtime.prepare(self.root, self.ndk)
        self.assertEqual(
            runtime.expected_vendored_directories(),
            runtime.runtime_vendored_directories(self.root, self.ndk),
        )
        self.assertFalse((self.root / "build/native-slicer/build/runtime").exists())

    def test_stale_native_notice_inventory_is_rejected(self) -> None:
        runtime.prepare(self.root, self.ndk)
        self.fingerprint = "changed-engine-inputs"
        with self.assertRaisesRegex(ValueError, "not bound"):
            runtime.runtime_vendored_directories(self.root, self.ndk)


if __name__ == "__main__":
    unittest.main()
