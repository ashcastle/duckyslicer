#!/usr/bin/env python3
"""Compare Qwen3 Q4 with and without the LoRA on an explicitly selected ARM64 AVD."""
from __future__ import annotations

import argparse
from pathlib import Path
import re
import subprocess

from build_corpus import ROOT, sha
from evaluate_android import SETS
from fetch_inputs import BASE, MODEL
from verify_package import ASSETS, MAIN, PROJECT, verify_source


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('lab', type=Path)
    parser.add_argument('--serial', required=True, help='Disposable ARM64 emulator serial')
    parser.add_argument('--ndk', type=Path, required=True)
    parser.add_argument('--adapter-only', action='store_true', help='Use previously run baseline logs')
    args = parser.parse_args()
    verify_source()
    adb = ['adb', '-s', args.serial]

    def shell(*cmd):
        return subprocess.check_output([*adb, 'shell', *cmd], text=True).strip()

    if shell('getprop', 'ro.kernel.qemu') != '1' or shell('getprop', 'ro.product.cpu.abi') != 'arm64-v8a':
        raise SystemExit('Use a disposable ARM64 emulator')
    if sha(args.lab/MODEL) != BASE[MODEL][1]:
        raise ValueError('Base hash mismatch')
    build = PROJECT/'build/duck-assist/arm64'
    subprocess.run(['cmake', '--build', str(build), '--target', 'duck_diagnosis_eval'], check=True)
    runtimes = list(args.ndk.glob('toolchains/llvm/prebuilt/*/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so'))
    if len(runtimes) != 1:
        raise ValueError('Expected one matching Android libc++ runtime')
    inputs = b''
    for split, (size, expected) in SETS.items():
        path = ROOT/(split+'.tsv')
        if sha(path) != expected:
            raise ValueError('Test split has changed')
        inputs += b''.join(line.split(b'\t', 1)[1]+b'\n' for line in path.read_bytes().splitlines())
    batch = args.lab/'arm-symptoms.txt'
    batch.write_bytes(inputs)
    files = {
        'eval': build/'duck_diagnosis_eval', 'libc++_shared.so': runtimes[0],
        'q4.gguf': args.lab/MODEL, 'adapter.gguf': ASSETS/'advisor.gguf',
        'prompt.txt': MAIN/'res/raw/diagnosis.txt', 'labels.txt': ROOT/'zero-shot.txt', 'input.txt': batch,
    }
    target = shell('mktemp', '-d', '/data/local/tmp/duckyqa.XXXXXXXX')
    if not re.fullmatch(r'/data/local/tmp/duckyqa\.[A-Za-z0-9]{8}', target):
        raise ValueError('Unexpected working directory')
    print('Temporary AVD directory', target)
    for key, value in files.items():
        subprocess.run([*adb, 'push', str(value), target+'/'+key], check=True)
        if shell('sha256sum', target+'/'+key).split()[0] != sha(value):
            raise ValueError('Transfer failed for ' + key)
    shell('chmod', '700', target+'/eval')
    configs = {'adapter': 'prompt.txt adapter.gguf'}
    if not args.adapter_only:
        configs.update(base='prompt.txt', labels='labels.txt')
    for name, spec in configs.items():
        print('Running', name, flush=True)
        output = subprocess.check_output([*adb, 'exec-out',
            f'cd {target} && LD_LIBRARY_PATH=. ./eval q4.gguf {spec} <input.txt']).splitlines(keepends=True)
        if len(output) != sum(n for n, _ in SETS.values()):
            raise ValueError('Incomplete comparison')
        boundary = SETS['holdout'][0]
        for suffix, lines in [('holdout', output[:boundary]), ('ko', output[boundary:])]:
            (args.lab/f'android-{name}-{suffix}.log').write_bytes(b''.join(lines))


if __name__ == '__main__':
    main()
