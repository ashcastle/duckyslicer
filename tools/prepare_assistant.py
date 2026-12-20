#!/usr/bin/env python3
"""Build the pinned inference runtime. This never fetches weights or trains a model."""
from __future__ import annotations

import argparse
import fcntl
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
INPUTS = ROOT / 'native/assistant'
WORK = ROOT / 'build/duck-assist'


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b''):
            h.update(chunk)
    return h.hexdigest()


def prepare(lock: dict[str, str]) -> Path:
    digest = lock['LLAMA_CPP_SHA256']
    archive = WORK/'llama.tar.gz'
    if not archive.is_file() or sha256(archive) != digest:
        with tempfile.TemporaryDirectory(dir=WORK) as tmp:
            target = Path(tmp)/'llama.tar.gz'
            subprocess.run(['curl', '--proto', '=https', '--proto-redir', '=https',
                            '--fail', '--silent', '--show-error', '--location', '--retry', '3',
                            '--output', str(target), lock['LLAMA_CPP_URL']], check=True)
            if sha256(target) != digest:
                raise SystemExit('llama.cpp source checksum mismatch')
            os.replace(target, archive)

    directory = WORK / ('src-' + digest)
    if not directory.exists():
        with tempfile.TemporaryDirectory(dir=WORK) as tmp:
            extracted = Path(tmp)/'src'
            extracted.mkdir()
            subprocess.run(['tar', '-xzf', str(archive), '--strip-components=1', '-C', str(extracted)], check=True)
            os.replace(extracted, directory)
    if (directory/'LICENSE').read_bytes() != (INPUTS/'LLAMA-LICENSE.txt').read_bytes():
        raise SystemExit('llama.cpp license changed')
    return directory


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--host', action='store_true', help='Build desktop evaluation CLI only')
    parser.add_argument('--ndk', type=Path)
    parser.add_argument('--out', type=Path, help='Destination path for the unstripped Android library')
    args = parser.parse_args()
    if not args.host and (not args.ndk or not args.out):
        parser.error('Android build requires --ndk and --out')
    WORK.mkdir(parents=True, exist_ok=True)
    with (WORK/'build.lock').open('a') as guard:
        fcntl.flock(guard, fcntl.LOCK_EX)
        lock = dict(row.split('=', 1) for row in (INPUTS/'sources.env').read_text().splitlines() if row)
        source = prepare(lock)
        build = WORK / ('host' if args.host else 'arm64')
        env = {**os.environ, 'GIT_CEILING_DIRECTORIES': str(WORK)}
        cmd = ['cmake', '-S', str(INPUTS), '-B', str(build), '-G', 'Ninja',
               f'-DLLAMA_SOURCE={source}', '-DCMAKE_BUILD_TYPE=Release',
               '-DLLAMA_BUILD_COMMIT=' + lock['LLAMA_CPP_COMMIT'][:12]]
        if not args.host:
            toolchain = args.ndk.resolve()/'build/cmake/android.toolchain.cmake'
            cmd.extend([f'-DCMAKE_TOOLCHAIN_FILE={toolchain}', '-DANDROID_ABI=arm64-v8a',
                        '-DANDROID_PLATFORM=android-26', '-DANDROID_STL=c++_shared',
                        '-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON'])
        jobs = max(1, int(os.environ.get('DUCKYSLICER_NATIVE_JOBS', '4')))
        subprocess.run(cmd, cwd=WORK, env=env, check=True)
        subprocess.run(['cmake', '--build', str(build), '--target', 'duck_assist',
                        '--parallel', str(jobs)], cwd=WORK, env=env, check=True)
        if not args.host:
            args.out.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(dir=args.out.parent) as tmp:
                result = Path(tmp)/'libduck_assist.so'
                shutil.copy2(build/'libduck_assist.so', result)
                os.replace(result, args.out)


if __name__ == '__main__':
    main()
