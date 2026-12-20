#!/usr/bin/env python3
"""Compose original utterances and attributed CC BY matrix rows, offline."""
from __future__ import annotations

import argparse
import hashlib
import json
import random
import re
import unicodedata
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent
LABELS = (ROOT / 'issue_ids.txt').read_text().splitlines()
FIXED_TEST = '4edb285a1acf570a57ca1312db166070a5ebeb47a057b2d1d7d586432d752e3c'
FIXED_CHALLENGE = 'a6230ae602724beaf48c1bc89a83ce534259449801a9e1e0ebcc63a551de370d'
MATRIX = 'Tinman-FP/guide/diagnostic-matrix.md'
MATRIX_HASH = 'ff42003f9d33b2bb51e353c8482a2d8777d39f0b545ad3d812162a4a81ffa9f1'
# Exclude rows mentioning specific controls, unrelated faults or multiple
# diagnoses. All selected matrix phrases have a single primary symptom.
DIRECT = {9, 10, 11, 12, 15, 16, 19, 21, 23, 25, 26, 27, 28, 29, 31, 34, 35,
          36, 37, 38, 39, 40, 41, 43, 44, 47, 49, 50, 53, 54, 55, 56, 58, 59,
          60, 62, 63, 66, 70, 72, 73, 80}


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def key(text):
    return ''.join(t for t in unicodedata.normalize('NFKC', text).casefold() if t.isalnum())


def read(name):
    for line in (ROOT / name).read_text().splitlines():
        row = line.split('\t')
        if row[0] not in LABELS or not all(x.strip() == x and x for x in row):
            raise ValueError(f'{name} invalid row {line!r}')
        yield row


def is_ko(text):
    return bool(re.search('[가-힣ㄱ-ㅎㅏ-ㅣ]', text))


def variants(label, text, settings, rng):
    """Augment only the training split. Keep source family IDs for auditing."""
    ko = is_ko(text)
    mat = rng.choice(('PLA', 'PLA+', 'PETG', 'ABS', 'ASA', 'TPU', 'PA', 'PLA-CF'))
    nozzle = rng.choice(('0.2', '0.4', '0.4', '0.6', '0.8'))
    tool = rng.choice(('Klipper', 'Ender 3', 'A1', 'P1S', 'Voron', 'K1', 'Orca', 'Prusa', 'Cura'))
    if ko:
        context = rng.choice((mat, f'{tool} {mat}', f'{nozzle} 노즐', tool, f'{mat} 쓰는데', '프린터 초보입니다', 'FDM', '0.2mm 레이어'))
        yield context + rng.choice((' ', ' / ', ' ', ', ')) + text
        yield rng.choice(('', '초본데 ', '도와주세요 ', '인쇄할 때 ', '설정 질문이요 ', '어떡하죠 ')) + text + rng.choice((' ㅠㅠ', ' 뭘 바꿔야 되죠?', ' 어케해요', ' 고치고싶어요', ' 확인 좀', ';;', '..', 'ㅜㅜ', ' 뭐가 문제일까요'))
        short = text.replace(' ', '')
        yield short + rng.choice(('', 'ㅠ', '??', '고쳐줘', '왜이럼', 'ㅡㅡ'))
        # Add a slicer control name to only one variant. Some controls are
        # unrelated distractors, so the symptom matters more than the UI term.
        topic = label if rng.random() < 0.72 else rng.choice(LABELS)
        term = rng.choice(settings[topic][0 if rng.random() < .75 else 1])
        yield rng.choice((f'{term} 관련해서 {text}', f'{text}. {term} 때문인가요?', f'{term} 설정 확인 중인데 {text}'))
    else:
        yield rng.choice((f'{tool} / {mat}', f'{nozzle} mm nozzle', tool, f'Printing with {mat}', 'FDM print')) + ': ' + text
        yield rng.choice(('Help! ', 'Why does this happen? ', 'Any ideas? ', 'My issue: ', 'Please help, ')) + text.lower()
        term = rng.choice(settings[label if rng.random() < .7 else rng.choice(LABELS)][1])
        yield f'{text}. Should I check {term.lower()}?'


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('lab', type=Path)
    parser.add_argument('--original', action='store_true', help='Rebuild the 5,290-example pilot')
    parser.add_argument('--phrases-only', action='store_true', help='Rebuild the 7,575-example second corpus')
    parser.add_argument('--before-ko', action='store_true', help='Rebuild the 8,892-example third corpus')
    parser.add_argument('--before-nuance', action='store_true', help='Rebuild the 11,703-example corpus')
    args = parser.parse_args()
    expanded = not (args.original or args.phrases_only)
    improved = expanded and not args.before_ko
    nuance = improved and not args.before_nuance
    out = args.lab/'corpus'
    out.mkdir(exist_ok=True, parents=True)
    if sha(ROOT/'holdout.tsv') != FIXED_TEST:
        raise SystemExit('The sealed evaluation split has changed')
    matrix = args.lab/'sources'/MATRIX
    if sha(matrix) != MATRIX_HASH:
        raise SystemExit('Unexpected matrix digest')
    matrix_lines = matrix.read_text().splitlines()
    settings = {label: (ko.split('|'), en.split('|')) for label, ko, en in read('settings.tsv')}
    assert list(settings) == LABELS
    dev = [dict(label=l, text=t, source='dev') for l, t in read('dev.tsv')]
    excluded = {key(t) for _, t in read('holdout.tsv')}
    if len(excluded) != 216 or len(dev) != 144 or len(excluded | {key(x['text']) for x in dev}) != 360:
        raise ValueError('Duplicate in evaluation splits')
    excluded.update(key(d['text']) for d in dev)
    if sha(ROOT/'challenge-ko.tsv') != FIXED_CHALLENGE:
        raise SystemExit('Korean challenge set has changed')
    excluded.update(key(t) for _, t in read('challenge-ko.tsv'))
    if len(excluded) != 480:
        raise ValueError('Overlapping test sets')
    if sha(ROOT/'context-ko.tsv') != '4b62e176fffd9cf7412a5927484afb0d90b7c6707ded1612a79b5b9fd0d9d355':
        raise SystemExit('Context development split has changed')
    excluded.update(key(t) for _, t in read('context-ko.tsv'))
    if len(excluded) != 528:
        raise ValueError('Duplicate in the context split')
    seeds = []
    for name in ('expressions', 'contrasts'):
        for i, (l, t) in enumerate(read(name+'.tsv'), 1):
            seeds.append((l, t, f'{name}:{i}'))
    if expanded:
        for i, (label, text) in enumerate(read('informal.tsv'), 1):
            seeds.append((label, text, f'informal:{i}'))
        for i, (label, ref, check, ko, en) in enumerate(read('measured.tsv'), 1):
            for text in (ko, en):
                seeds.append((label, text, f'measured:{i}'))
    if improved:
        for i, (label, ref, check, ko, en) in enumerate(read('studies.tsv'), 1):
            for text in (ko, en):
                seeds.append((label, text, f'studies:{i}'))
        for i, (label, text) in enumerate(read('workshop-ko.tsv'), 1):
            seeds.append((label, text, f'workshop:{i}'))
        for i, (label, style, text) in enumerate(read('synthetic-ko.tsv'), 1):
            if int(style) not in range(12) or not is_ko(text):
                raise ValueError('Invalid paraphrase')
            seeds.append((label, text, f'synthetic:{i}'))
    if nuance:
        for i, (label, ref, check, ko, en) in enumerate(read('faults.tsv'), 1):
            for text in (ko, en):
                seeds.append((label, text, f'faults:{i}'))
        for i, (_, _, examples) in enumerate(read('nuance.tsv'), 1):
            for text in examples.split('|'):
                seeds.append(('other', text, f'resolved:{i}'))
    matrix_ids = {}
    for i, (label, refs, action, ko, en) in enumerate(read('evidence.tsv'), 1):
        for text in (ko, en):
            seeds.append((label, text, f'evidence:{i}'))
        for ref in refs.split(','):
            if ref.startswith('X'):
                index = int(ref[1:])
                if index in DIRECT:
                    assert matrix_ids.setdefault(index, label) == label
    assert set(matrix_ids) == DIRECT
    for line, label in sorted(matrix_ids.items()):
        phrase = matrix_lines[line-1].split('|')[1].strip()
        if not phrase or len(phrase) > 130 or '[' in phrase:
            raise ValueError(f'Unexpected matrix cell {line}')
        seeds.append((label, phrase, f'matrix:{line}'))

    seen, train, originals = {}, [], []
    dropped = Counter()
    def add(label, text, source, augmented=False):
        k = key(text)
        if not k:
            raise ValueError(text)
        if k in excluded:
            dropped['reserved'] += 1
            return False
        if k in seen:
            if seen[k] != label:
                raise ValueError(f'Conflicting labels for {text}')
            dropped['duplicate'] += 1
            return False
        seen[k] = label
        train.append(dict(text=text, label=label, source=source, augmented=augmented))
        return True

    for row in seeds:
        if add(*row):
            originals.append(row)
    for label, text, source in originals:
        rng = random.Random('v1/' + text)
        for variant in variants(label, text, settings, rng):
            add(label, variant, source, True)
    if nuance:
        # Teach the difference between the stated problem and an already resolved one.
        # Prefixes are specific to the target. Never join two arbitrary complaints.
        contexts = {k: pre.split('|') for k, pre, _ in read('nuance.tsv')}
        for label, text, source in originals:
            if label == 'other' or not source.startswith(('workshop:', 'informal:', 'studies:')):
                continue
            if not is_ko(text):
                continue
            rng = random.Random('context-v1/' + text)
            extra = rng.choice(contexts[label])
            add(label, f'{extra} {text}', source, True)
            if source.startswith(('informal:', 'workshop:')):
                informal = text.replace(' ', '')
                add(label, extra.replace(' ', '') + rng.choice((' ', '... ', 'ㅠ ')) + informal, source, True)
    # Productive Korean predicates are crossed only with compatible subjects.
    # These are generated data, never counted as observed or independent cases.
    if not args.original:
        for row, (label, subjects, predicates) in enumerate(read('phrases.tsv'), 1):
            source = f'phrases:{row}'
            for noun in subjects.split('|'):
                for predicate in predicates.split('|'):
                    rng = random.Random('ko/' + noun + '/' + predicate)
                    phrase = noun + ' ' + predicate
                    add(label, phrase, source, True)
                    if rng.random() < .7:
                        if rng.random() < .45:
                            phrase = phrase.replace(' ', '')
                        before = rng.choice(('이거 ', '3d프린터 ', '아니 ', '잘되다가 ', '초보 질문입니다. ',
                                             '엔더 3 쓰고 있구요 ', 'ㅜㅜ ', 'bambu a1 ', '새 필라로 ', '0.4노즐로 ', ''))
                        after = rng.choice((' 해결법좀요', 'ㅠ', ' 어카죠', '...', ' 어떻게 잡나요?', ' 도와주세요',
                                            ' 뭐부터 봐야 하나요', ' 원인이 뭔가요', ' ㅜㅜㅜ', ' 왜 이래?', ''))
                        add(label, before + phrase + after, source, True)
    assert not set(seen) & excluded
    random.Random(1220).shuffle(train)
    stats = dict(seed_counts=Counter(s.split(':')[0] for _, _, s in originals),
                 seeds=len(originals), train=len(train), dev=len(dev), held_out=216,
                 ko=sum(is_ko(x['text']) for x in train), labels=Counter(x['label'] for x in train),
                 excluded=dropped, sha256={})
    for name, data in (('train', train), ('dev', dev)):
        path = out/(name+'.jsonl')
        path.write_text(''.join(json.dumps(x, ensure_ascii=False) + '\n' for x in data))
        stats['sha256'][path.name] = sha(path)
    for name in ('expressions.tsv', 'contrasts.tsv', 'evidence.tsv', 'dev.tsv', 'holdout.tsv', 'settings.tsv'):
        stats['sha256'][name] = sha(ROOT/name)
    if not args.original:
        stats['sha256']['phrases.tsv'] = sha(ROOT/'phrases.tsv')
    if expanded:
        for name in ('measured.tsv', 'informal.tsv'):
            stats['sha256'][name] = sha(ROOT/name)
    if improved:
        for name in ('studies.tsv', 'workshop-ko.tsv', 'synthetic-ko.tsv', 'challenge-ko.tsv', 'issue_ids.txt'):
            stats['sha256'][name] = sha(ROOT/name)
        stats['challenge_ko'] = 120
    if nuance:
        stats['context_dev'] = 48
        for name in ('nuance.tsv', 'faults.tsv', 'context-ko.tsv'):
            stats['sha256'][name] = sha(ROOT/name)
    stats['sha256'][MATRIX] = MATRIX_HASH
    (out/'manifest.json').write_text(json.dumps(stats, indent=2, sort_keys=True)+'\n')
    print(json.dumps(stats, ensure_ascii=False))


if __name__ == '__main__':
    main()
