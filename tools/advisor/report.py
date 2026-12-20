#!/usr/bin/env python3
"""Summarize fixed benchmark runs. The checked-in report contains only aggregates."""
from __future__ import annotations

import argparse
from collections import defaultdict
import hashlib
import json
import math
from pathlib import Path
import statistics

from build_corpus import key
from evaluate_android import SETS
from korean import KoreanSignals
from score import evaluate, score_rows, summary, LABELS, ROOT
from verify_package import ASSETS, verify_source


def decision_metrics(cases):
    eligible = [r for r in cases if r['gate'] == 'ok']
    direct = [r for r in eligible if r['display'] == 'show']
    ask = [r for r in eligible if r['display'] == 'ask']
    return {
        'warning_or_too_short': len(cases) - len(eligible),
        'immediate_suggestion': len(direct),
        'immediate_correct': sum(r['top1'] for r in direct),
        'ask_or_abstain': len(ask),
        'ask_with_visible_match': sum(r['gold'] in (r['first'], r['second']) and r['gold'] != 'other'
                                      for r in ask),
        'abstained_on_other': sum(r['gold'] == r['first'] == 'other' for r in ask),
        'out_of_scope': sum(r['gold'] == 'other' for r in cases),
        'out_of_scope_shown_as_diagnosis': sum(r['gold'] == 'other' for r in direct),
    }


def overlap_summary(source, expected_hash, cases):
    """Audit surface overlap only. Semantic paraphrases can still occur across splits."""
    data = source.read_bytes()
    if hashlib.sha256(data).hexdigest() != expected_hash:
        raise ValueError('The evaluation must use the corpus that produced the adapter')
    keys = {key(json.loads(row)['text']) for row in data.splitlines()}
    if any(key(row['text']) in keys for row in cases):
        raise ValueError('An evaluation example occurred in the training set')

    def grams(text):
        return {text[i:i+3] for i in range(len(text)-2)} or {text}

    index = defaultdict(set)
    records = []
    for ident, text in enumerate(keys):
        features = grams(text)
        records.append(features)
        for term in features:
            index[term].add(ident)
    low = []
    similar = []
    for case in cases:
        features = grams(key(case['text']))
        matches = set().union(*(index[t] for t in features))
        closest = max((len(features & records[i]) / len(features | records[i]) for i in matches), default=0)
        if closest < .5:
            low.append(case)
        if closest >= .8:
            similar.append(case)
    return {
        'method': 'Maximum set Jaccard of normalized character trigrams against any training row',
        'exact_after_normalization': 0,
        'below_0.50': summary(low),
        'at_least_0.80': summary(similar),
    }


def load_app(folder):
    data = [json.loads(row) for row in (folder/'events.jsonl').read_text().splitlines()]
    timings = [row['ms'] for row in data]
    if len(data) != sum(n for n, _ in SETS.values()) or min(timings) <= 0:
        raise ValueError('Incomplete Android service report')
    summaries = {}
    combined = []
    for split, (n, digest) in SETS.items():
        fixture = ROOT / (split+'.tsv')
        if hashlib.sha256(fixture.read_bytes()).hexdigest() != digest:
            raise ValueError('Unexpected evaluation inputs')
        gold = [row.split('\t', 1) for row in fixture.read_text().splitlines()]
        events = [row for row in data if row['dataset'] == split]
        if [row['index'] for row in events] != list(range(n)):
            raise ValueError('Android output order mismatch')
        cases = score_rows(gold, [row['scores'] for row in events])
        for row, case in zip(events, cases):
            if row['first'] != case['pred'] or row['second'] not in ('-', case['alt']):
                raise ValueError('Android ranking and raw scores disagree')
            if row['display'] == 'show' and (row['first'] == 'other' or case['gap'] < 2.499):
                raise ValueError('Ambiguous result presented directly')
            case.update(row)
        summaries[split] = summary(cases)
        combined.extend(cases)
    summaries['combined'] = summary(combined)
    summaries['by_issue'] = {
        label: summary([r for r in combined if r['gold'] == label])['all'] for label in LABELS
    }
    summaries['decisions'] = decision_metrics(combined)
    summaries['decisions_ko'] = decision_metrics([row for row in combined if row['ko']])
    summaries['timing_ms'] = dict(first=timings[0], median=statistics.median(timings[1:]),
                                   p95=sorted(timings[1:])[math.ceil(.95*(len(timings)-1))-1],
                                   maximum=max(timings))
    return summaries, combined


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('lab', type=Path, help='Directory with the native ARM64 comparison logs')
    parser.add_argument('events', type=Path, help='Directory from evaluate_android.py')
    parser.add_argument('out', type=Path, help='Aggregate report JSON')
    args = parser.parse_args()
    digest = verify_source()
    if (args.events/'model.txt').read_text().strip() != digest:
        raise ValueError('The recorded service is not running the packaged adapter')
    table = KoreanSignals(ASSETS/'korean.bin')
    training = json.loads((ROOT/'training.json').read_text())
    report = dict(
        platform='Android 16 (API 36) ARM64 emulator, 16 KiB pages, four virtual cores',
        scope='Authored Korean and English text fixtures only. No physical printer or field user data.',
        model_sha256=training['base_sha256'], adapter_sha256=digest,
        signals_sha256=hashlib.sha256((ASSETS/'korean.bin').read_bytes()).hexdigest(),
        fixture_sha256={k: v for k, (_, v) in SETS.items()},
        zero_prompt_sha256=hashlib.sha256((ROOT/'zero-shot.txt').read_bytes()).hexdigest(),
    )
    app, actual = load_app(args.events)
    for key, name, correction in [('base_short_prompt', 'android-base', False),
                                  ('base_label_descriptions', 'android-labels', False),
                                  ('lora_only', 'android-adapter', False),
                                  ('native_plus_korean', 'android-adapter', True)]:
        scores = {}
        all_rows = []
        for split in SETS:
            suffix = 'ko' if split == 'challenge-ko' else 'holdout'
            logs = args.lab/f'{name}-{suffix}.log'
            rows = evaluate(ROOT/(split+'.tsv'), logs, table if correction else None)
            scores[split] = summary(rows)
            all_rows.extend(rows)
        scores['combined'] = summary(all_rows)
        report[key] = scores
        if correction:
            report['native_and_app_top1_agree'] = sum(a['pred'] == b['pred'] for a, b in zip(actual, all_rows))
    # A separate reference for how far the small learned n-gram model gets by
    # itself. An unbounded scale avoids artificial ties from the app's clipping.
    lexical = KoreanSignals(ASSETS/'korean.bin')
    lexical.low, lexical.high = -math.inf, math.inf
    inputs = [(r['gold'], r['text']) for r in actual if r['ko']]
    zeros = [[0.] * len(LABELS) for _ in inputs]
    report['korean_features_alone_unclipped'] = summary(score_rows(inputs, zeros, lexical))['ko']
    report['android_service'] = app
    report['overlap_audit'] = overlap_summary(args.lab/'corpus/train.jsonl',
                                              training['corpus']['train.jsonl'], actual)
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2)+'\n')
    print(json.dumps(app, indent=2))


if __name__ == '__main__':
    main()
