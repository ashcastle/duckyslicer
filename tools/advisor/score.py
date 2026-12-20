#!/usr/bin/env python3
"""Evaluate logs from the exact C++ constrained decoder. No text leaves the computer."""
import argparse
import json
import math
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent
LABELS = (ROOT / 'issue_ids.txt').read_text().splitlines()


def korean(text):
    return bool(re.search('[가-힣ㄱ-ㅎㅏ-ㅣ]', text))


def evaluate(data, logfile, signals=None):
    source = [row.split('\t', 1) for row in data.read_text().splitlines() if row]
    if data.name == 'eval.tsv':
        source = [(LABELS[ord(label) - ord('A')], text) for label, text in source]
    scores = [list(map(float, row.split())) for row in logfile.read_text().splitlines()]
    return score_rows(source, scores, signals)


def score_rows(source, scores, signals=None):
    if not source or len(source) != len(scores):
        raise ValueError(f'Missing cases. Expected {len(source)}, found {len(scores)}')
    cases = []
    for (gold, text), outputs in zip(source, scores):
        if gold not in LABELS or len(outputs) != len(LABELS) or not all(map(math.isfinite, outputs)):
            raise ValueError('Invalid class or score')
        if signals is not None:
            outputs = signals.apply(text, outputs)
        ranked = sorted(zip(LABELS, outputs), key=lambda x: -x[1])
        pair = [key for key, _ in ranked[:2]]
        first = ranked[0][1]
        margin = first - ranked[1][1]
        cases.append(dict(gold=gold, ko=korean(text), text=text, pred=pair[0], alt=pair[1],
                          top1=gold == pair[0], top2=gold in pair, gap=round(margin, 3)))
    return cases


def summary(cases):
    subsets = {'all': cases, 'ko': [c for c in cases if c['ko']], 'en': [c for c in cases if not c['ko']]}
    return {key: dict(count=len(rows), top1=sum(c['top1'] for c in rows), top2=sum(c['top2'] for c in rows))
            for key, rows in subsets.items()}


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('logs', type=Path, nargs='+')
    parser.add_argument('--data', type=Path, default=ROOT/'holdout.tsv')
    parser.add_argument('--errors', action='store_true')
    parser.add_argument('--per-class', action='store_true')
    parser.add_argument('--signals', type=Path, help='Optional packaged Korean feature table')
    args = parser.parse_args()
    signals = None
    if args.signals:
        from korean import KoreanSignals
        signals = KoreanSignals(args.signals)
    for log in args.logs:
        cases = evaluate(args.data, log, signals)
        print(log.stem, json.dumps(summary(cases)))
        if args.errors:
            for case in cases:
                if not case['top1']:
                    print(case['gold'], '->', case['pred'], case['alt'], case['gap'], case['text'])
        if args.per_class:
            for label in LABELS:
                print(label, summary([c for c in cases if c['gold'] == label]))
