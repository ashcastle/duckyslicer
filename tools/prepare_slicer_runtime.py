#!/usr/bin/env python3
"""Reuse a verified engine, stage a small development copy, and retain full symbols."""

from __future__ import annotations

import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

if __package__:
    from .native_license_policy import discover_vendored_directories, expected_vendored_directories
else:
    from native_license_policy import discover_vendored_directories, expected_vendored_directories


ROOT = Path(__file__).resolve().parent.parent
LIBRARY = "libprusaslicer-jni.so"
SCHEMA = 2


def captured(*args: str | Path) -> str:
    return subprocess.check_output([str(arg) for arg in args], text=True).strip()


def sha256(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def engine_inputs(root: Path) -> list[Path]:
    native = root / "native/slicer-runtime"
    return sorted(
        [root / ".gitmodules", native / "versions.env", native / "build.sh"]
        + list(native.glob("*.patch"))
        + [path for path in (native / "overlay").rglob("*") if path.is_file()]
    )


def input_fingerprint(root: Path, ndk: Path) -> str:
    versions = dict(
        line.split("=", 1)
        for line in (root / "native/slicer-runtime/versions.env").read_text().splitlines()
        if "=" in line and not line.startswith("#")
    )
    properties = (ndk / "source.properties").read_text()
    if not re.search(r"Pkg.Revision\s*=\s*" + re.escape(versions["ANDROID_NDK_VERSION"]) + r"\s*$", properties, re.M):
        raise ValueError("Android NDK does not match versions.env")
    upstream = root / "third_party/android-slicer-runtime"
    for repo, key in [(upstream, "ANDROID_SLICER_RUNTIME_COMMIT"),
                      (upstream / "app/src/main/cpp/orcaslicer", "SLICER_ENGINE_COMMIT")]:
        if captured("git", "-C", repo, "rev-parse", "HEAD") != versions[key]:
            raise ValueError(f"Pinned source revision mismatch: {repo}")
        if captured("git", "-C", repo, "status", "--porcelain", "--untracked-files=no"):
            raise ValueError(f"Export upstream edits into native/slicer-runtime patches first: {repo}")
    records = [(str(path.relative_to(root)), sha256(path)) for path in engine_inputs(root)]
    return hashlib.sha256(json.dumps([SCHEMA, records, sha256(ndk / "source.properties")]).encode()).hexdigest()


def tool_directory(ndk: Path) -> Path:
    candidates = list((ndk / "toolchains/llvm/prebuilt").glob("*/bin/llvm-strip"))
    if len(candidates) != 1:
        raise ValueError("Expected exactly one NDK host toolchain")
    return candidates[0].parent


def validate_elf(path: Path, tools: Path, *, full: bool) -> str:
    if "AArch64" not in captured(tools / "llvm-readelf", "-h", path):
        raise ValueError(f"Not an Android ARM64 engine: {path}")
    sections = captured(tools / "llvm-readelf", "-SW", path)
    if ".symtab" not in sections or (".debug_info" in sections) != full:
        raise ValueError(f"Incorrect debug information in {path}")
    loads = [line for line in captured(tools / "llvm-readelf", "-lW", path).splitlines()
             if line.strip().startswith("LOAD ")]
    if not loads or any(int(line.split()[-1], 16) != 16384 for line in loads):
        raise ValueError(f"Engine is not 16 KB aligned: {path}")
    needed = set(re.findall(r"Shared library: \[(.*?)\]", captured(tools / "llvm-readelf", "-d", path)))
    if needed - {"libc.so", "libc++_shared.so", "libdl.so", "liblog.so", "libm.so"}:
        raise ValueError(f"Unexpected engine dependencies: {sorted(needed)}")
    match = re.search(r"Build ID: ([0-9a-f]+)", captured(tools / "llvm-readelf", "-n", path))
    if not match:
        raise ValueError("Engine has no Build ID")
    return match[1]


def validate_release_import(root: Path, metadata: Path, full: Path, tools: Path) -> frozenset[str]:
    """Migrate a legacy output only when a recorded release proves its provenance."""
    record = json.loads(metadata.read_text())
    apk = metadata.parent / record["unsignedAsset"]
    if sha256(apk) != record["unsignedSha256"]:
        raise ValueError("Recorded release APK checksum mismatch")
    for path in engine_inputs(root):
        original = subprocess.check_output(["git", "-C", str(root), "show",
                                            f"{record['sourceCommit']}:{path.relative_to(root)}"])
        if hashlib.sha256(original).hexdigest() != sha256(path):
            raise ValueError(f"Engine input differs from recorded release: {path}")
    with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory() as temporary:
        candidate = Path(temporary) / LIBRARY
        subprocess.run([str(tools / "llvm-strip"), "--strip-unneeded", "-o", str(candidate), str(full)], check=True)
        released = archive.read(f"lib/arm64-v8a/{LIBRARY}")
        if sha256(candidate) != hashlib.sha256(released).hexdigest():
            raise ValueError("Existing engine does not match the recorded release APK")
        notices = archive.read("assets/legal/THIRD_PARTY_LICENSES.txt").decode("utf-8")
        released_components = set(re.findall(r"^- native:orca-vendored-([^@\s]+)@", notices, re.M))
        expected = expected_vendored_directories()
        if released_components != {name.lower() for name in expected}:
            raise ValueError("Recorded release native license inventory does not match reviewed policy")
    print("Verified legacy engine against the recorded release APK and engine inputs.", flush=True)
    return expected


def observed_vendored_directories(root: Path) -> frozenset[str]:
    dependencies = captured("ninja", "-C", root / "build/native-slicer/build/runtime", "-t", "deps")
    observed = discover_vendored_directories(dependencies)
    if observed != expected_vendored_directories():
        raise ValueError("Built engine native license inventory does not match reviewed policy")
    return observed


def cached_full_matches(record: dict, fingerprint: str, full: Path) -> bool:
    vendored = record.get("vendoredDirectories")
    return (record.get("schema") == SCHEMA and record.get("fingerprint") == fingerprint
            and isinstance(vendored, list) and bool(vendored)
            and all(isinstance(name, str) for name in vendored)
            and full.is_file() and record.get("fullSha256") == sha256(full))


def runtime_vendored_directories(root: Path, ndk: Path) -> frozenset[str]:
    """Read observations bound to the engine, without requiring its object files."""
    record = json.loads((root / "build/native-slicer/cache/runtime-arm64-v8a.json").read_text())
    full = root / "build/native-slicer/output/arm64-v8a" / LIBRARY
    if not cached_full_matches(record, input_fingerprint(root, ndk), full):
        raise ValueError("Native license inventory is not bound to the current verified engine")
    observed = record.get("vendoredDirectories")
    if not isinstance(observed, list) or not all(isinstance(name, str) for name in observed):
        raise ValueError("Verified engine has no native license inventory")
    return frozenset(observed)


def prepare(root: Path, ndk: Path, import_release: Path | None = None) -> dict:
    work = root / "build/native-slicer"
    full = work / "output/arm64-v8a" / LIBRARY
    light = work / "light/arm64-v8a" / LIBRARY
    manifest = work / "cache/runtime-arm64-v8a.json"
    manifest.parent.mkdir(parents=True, exist_ok=True)
    tools = tool_directory(ndk)
    with (manifest.parent / "runtime.lock").open("w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        fingerprint = input_fingerprint(root, ndk)
        try:
            previous = json.loads(manifest.read_text())
        except (FileNotFoundError, json.JSONDecodeError):
            previous = {}
        if not isinstance(previous, dict):
            previous = {}
        reusable = cached_full_matches(previous, fingerprint, full)
        vendored = frozenset(previous["vendoredDirectories"]) if reusable else frozenset()
        if not reusable and import_release is not None:
            validate_elf(full, tools, full=True)
            vendored = validate_release_import(root, import_release, full, tools)
            reusable = True
        if not reusable:
            print("Engine inputs changed or no verified cache exists; rebuilding native engine.", flush=True)
            # Detach the current alias before build.sh copies into it. Archived hard
            # links must remain immutable, even when an engine rebuild fails.
            if full.exists():
                try:
                    old_id = validate_elf(full, tools, full=True)
                except (ValueError, subprocess.CalledProcessError):
                    print("Discarding invalid generated engine output before rebuilding.", flush=True)
                else:
                    old_archive = work / "symbols" / old_id / "arm64-v8a" / LIBRARY
                    old_archive.parent.mkdir(parents=True, exist_ok=True)
                    if not old_archive.exists():
                        os.link(full, old_archive)
                    elif sha256(old_archive) != sha256(full):
                        raise ValueError("Archived Build ID has different engine contents")
                full.unlink()
            subprocess.run([str(root / "native/slicer-runtime/build.sh")], cwd=root,
                           env={**os.environ, "ANDROID_NDK_HOME": str(ndk)}, check=True)
            if input_fingerprint(root, ndk) != fingerprint:
                raise ValueError("Engine inputs changed during compilation; cache was not recorded")
            vendored = observed_vendored_directories(root)
        else:
            print("Reusing verified native engine; no C++ compilation required.", flush=True)
        if vendored != expected_vendored_directories():
            raise ValueError("Verified engine has an incomplete native license inventory")
        build_id = validate_elf(full, tools, full=True)
        full_hash = sha256(full)
        archived = work / "symbols" / build_id / "arm64-v8a" / LIBRARY
        archived.parent.mkdir(parents=True, exist_ok=True)
        if not archived.exists():
            os.link(full, archived)
        elif sha256(archived) != full_hash:
            raise ValueError("Archived Build ID has different engine contents")
        if not (previous.get("fullSha256") == full_hash and light.is_file()
                and previous.get("lightSha256") == sha256(light)):
            light.parent.mkdir(parents=True, exist_ok=True)
            temporary = light.with_suffix(".so.tmp")
            try:
                subprocess.run([str(tools / "llvm-strip"), "--strip-debug", "-o", str(temporary), str(full)], check=True)
                if validate_elf(temporary, tools, full=False) != build_id:
                    raise ValueError("Light engine Build ID differs from full engine")
                exports = lambda path: captured(tools / "llvm-nm", "-D", "--defined-only", "--format=posix", path)
                if exports(full) != exports(temporary):
                    raise ValueError("Light engine exports differ from full engine")
                temporary.replace(light)
            finally:
                temporary.unlink(missing_ok=True)
        result = {"schema": SCHEMA, "fingerprint": fingerprint, "buildId": build_id,
                  "fullSha256": full_hash, "lightSha256": sha256(light),
                  "symbols": str(archived.relative_to(root)),
                  "vendoredDirectories": sorted(vendored),
                  "fullBytes": full.stat().st_size, "lightBytes": light.stat().st_size}
        payload = json.dumps(result, indent=2) + "\n"
        if not manifest.exists() or manifest.read_text() != payload:
            temporary = manifest.with_suffix(".json.tmp")
            temporary.write_text(payload)
            temporary.replace(manifest)
        print(f"Engine: {result['fullBytes'] / 2**20:.1f} MiB full / {result['lightBytes'] / 2**20:.1f} MiB development; symbols: {archived}", flush=True)
        return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--import-release", type=Path, help="One-time migration of an existing engine from a verified local release")
    args = parser.parse_args()
    prepare(ROOT, args.ndk.resolve(), args.import_release)
