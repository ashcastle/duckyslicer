#!/usr/bin/env python3
"""Run the sealed cases through the debug workbench's private, bound Android service."""
from __future__ import annotations

import argparse
import hashlib
import json
import math
from pathlib import Path
import re
import subprocess

from build_corpus import FIXED_CHALLENGE, FIXED_TEST, LABELS, ROOT
from verify_package import verify_source

APP = 'com.ashcastle.duckyslicer.workbench'
TEST = 'com.ashcastle.duckyslicer.AdvisorInstrumentedTest'
SETS = {'holdout': (216, FIXED_TEST), 'challenge-ko': (120, FIXED_CHALLENGE)}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--serial', required=True, help='Explicit adb serial for the installed .workbench debug app')
    parser.add_argument('out', type=Path, help='New output directory outside the source tree')
    args = parser.parse_args()
    digest = verify_source()
    adb = ['adb', '-s', args.serial]
    subprocess.run([*adb, 'shell', 'run-as', APP, 'mkdir', '-p', 'cache'], check=True)
    for key, (size, expected) in SETS.items():
        content = (ROOT/(key+'.tsv')).read_bytes()
        if hashlib.sha256(content).hexdigest() != expected or len(content.splitlines()) != size:
            raise ValueError(f'Mismatched {key} fixture')
        subprocess.run([*adb, 'shell', '-T', f"run-as {APP} sh -c 'cat > cache/advisor-{key}.tsv'"],
                       input=content, check=True)
    args.out.mkdir(parents=True)
    job = [*adb, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'class', TEST, '-e', 'advisorFixture', 'v1',
           APP+'.test/androidx.test.runner.AndroidJUnitRunner']
    count = {k: 0 for k in SETS}
    passed = False
    with subprocess.Popen(job, stdout=subprocess.PIPE, text=True) as proc, (args.out/'events.jsonl').open('x') as out:
        for line in proc.stdout:
            if 'ADVISOR_MODEL ' in line:
                if line.partition('ADVISOR_MODEL ')[-1].strip() != digest:
                    raise ValueError('Unexpected APK adapter')
                (args.out/'model.txt').write_text(digest+'\n')
            if 'OK (1 test)' in line:
                passed = True
            if 'ADVISOR_ROW ' not in line:
                if re.search(r'Error|Exception|Failure|FAILED|INSTRUMENTATION_CODE', line):
                    print(line.rstrip()[:320], flush=True)
                continue
            key, i, elapsed, first, second, display, gate, *data = line.partition('ADVISOR_ROW ')[-1].split()
            logits = [float(v) for v in data]
            if (key not in count or int(i) != count[key] or first not in LABELS or
                    second not in LABELS+['-'] or display not in ('show', 'ask') or gate not in ('ok', 'skip') or
                    len(logits) != len(LABELS) or not all(math.isfinite(v) for v in logits)):
                raise RuntimeError('Invalid Android output')
            event = dict(dataset=key, index=int(i), ms=int(elapsed), first=first, second=second,
                         display=display, gate=gate, scores=logits)
            out.write(json.dumps(event)+'\n')
            out.flush()
            count[key] += 1
            if int(i) % 24 == 0 or count[key] == SETS[key][0]:
                print(key, count[key], '/', SETS[key][0], 'last', elapsed, 'ms', flush=True)
    if (proc.returncode or not passed or not (args.out/'model.txt').exists() or
            any(count[key] != size for key, (size, _) in SETS.items())):
        raise SystemExit(f'Incomplete Android inference run {count}')
    print('Completed Android inference', count)


if __name__ == '__main__':
    main()
