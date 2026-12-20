#!/usr/bin/env python3
"""Offline checks for the shipped LoRA. No ML runtime, network or base model required."""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
import re
import struct
from zipfile import ZipFile

if __package__:
    from .package_adapter import notes as build_notes
else:
    from package_adapter import notes as build_notes

ROOT = Path(__file__).resolve().parent
PROJECT = ROOT.parents[1]
MAIN = PROJECT / 'android/app/src/main'
PACKAGE = MAIN / 'java/com/ashcastle/duckyslicer'
ASSETS = MAIN / 'assets/advisor'
FILES = ('advisor.gguf', 'korean.bin', 'notes.json', 'SOURCES.txt')


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def check(ok, reason):
    if not ok:
        raise ValueError('On-device advisor: ' + reason)


def verify_source():
    labels = (ROOT/'issue_ids.txt').read_text().splitlines()
    check(len(set(labels)) == len(labels) == 24, 'unexpected taxonomy')
    kotlin = (PACKAGE/'AdvisorLogic.kt').read_text()
    native = (PROJECT/'native/assistant/classifier.cpp').read_text()
    decl = native.split('constexpr const char * labels[] = {', 1)[-1].split('};', 1)[0]
    check(re.findall(r'\("([a-z]+)", R\.string\.advisor_', kotlin) == labels, 'Kotlin label order')
    check(re.findall(r'"([a-z]+)"', decl) == labels, 'native label order')
    training = json.loads((ROOT/'training.json').read_text())
    corpus = json.loads((ROOT/'corpus.json').read_text())
    check(all(corpus['sha256'].get(k) == v for k, v in training['corpus'].items()), 'wrong corpus manifest')
    check(set(corpus['labels']) == set(labels) and sum(corpus['labels'].values()) == corpus['train'],
          'class counts do not match the training set')
    check(sum(corpus['seed_counts'].values()) == corpus['seeds'] and
          all(epoch['train_cases'] == corpus['train'] for epoch in training['history']), 'training record mismatch')
    for name, expected in corpus['sha256'].items():
        if name.endswith(('.tsv', '.txt')):
            check(digest((ROOT/name).read_bytes()) == expected, f'changed input {name}')
    storage = (PACKAGE/'AdvisorStorage.kt').read_text()
    prompt = (MAIN/'res/raw/diagnosis.txt').read_bytes().rstrip()
    data = (ASSETS/'advisor.gguf').read_bytes()
    check(data[:4] == b'GGUF' and len(data) > 24, 'invalid GGUF')
    params = training['config']
    tensor_count = 2 * params['depth'] * len(params['targets'].split(','))
    check(struct.unpack_from('<Q', data, 8)[0] == tensor_count, 'wrong adapter tensor count')
    base = training['base_sha256']
    check(training['adapter_sha256'] == digest(data), 'adapter hash')
    check(training['prompt_sha256'] == digest(prompt) and prompt.count(b'{{symptom}}') == 1, 'prompt hash')
    for field, expected in [('DIGEST', base), ('ADAPTER_DIGEST', digest(data)), ('PROMPT_DIGEST', digest(prompt))]:
        check(f'const val {field} = "{expected}"' in storage, 'Android ' + field)
    korean = json.loads((ROOT/'korean.json').read_text())
    features = (ASSETS/'korean.bin').read_bytes()
    check(features[:4] == b'KOG1' and ','.join(labels).encode() in features[:512], 'Korean label order')
    check(len(features) == korean['bytes'] and
          struct.unpack_from('>I', features, 6 + len(','.join(labels).encode()))[0] == korean['features'],
          'Korean table size')
    check(korean['sha256'] == digest(features) and
          f'const val SIGNALS_DIGEST = "{digest(features)}"' in storage, 'Korean feature hash')
    check(korean['training_sha256'] == training['corpus']['train.jsonl'], 'Korean feature corpus')
    for marker in ('adapter', 'lora', ','.join(labels), base, digest(prompt)):
        check(marker.encode() in data[:4096], f'GGUF metadata {marker}')
    sources = (ASSETS/'SOURCES.txt').read_text()
    for marker in (base, digest(data), 'William Tinney', 'creativecommons.org/licenses/by/4.0/', 'Apache License'):
        check(marker in sources, 'missing attribution or model hash')
    pinned = json.loads((ROOT/'sources.json').read_text())
    expanded = 'faults.tsv' in corpus['sha256']
    for author, repo in pinned['repositories'].items():
        if expanded or author != 'joanna-':
            check(repo['commit'] in sources and repo['credit'] in sources, 'missing credit for ' + repo['repo'])
    for key, paper in pinned['articles'].items():
        if expanded or key != 'P103':
            check(paper['doi'] in sources and ', '.join(paper['authors']) in sources, 'missing citation for ' + key)
    notes = json.loads((ASSETS/'notes.json').read_text())
    check(notes == json.loads(build_notes()), 'stale local evidence or source links')
    check(set(notes) == set(labels)-{'other'}, 'evidence coverage')
    for issue, row in notes.items():
        check(row.get('url', '').startswith(('https://github.com/', 'https://doi.org/')) and
              all(row.get(k) for k in ('ko', 'en', 'title')), 'invalid evidence for ' + issue)
    return training['adapter_sha256']


def verify_archive(archive: ZipFile, prefix: str = ''):
    names = archive.namelist()
    folder = prefix + 'assets/advisor/'
    check([f for f in names if f.lower().endswith(('.gguf', '.safetensors'))] == [folder+'advisor.gguf'],
          'the app should include only the trained adapter')
    for name in FILES:
        key = folder + name
        source = (ASSETS/name).read_bytes()
        check(names.count(key) == 1 and archive.getinfo(key).file_size == len(source) and archive.read(key) == source,
              'inconsistent package asset ' + name)


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('artifact', type=Path, nargs='?', help='Built APK or AAB')
    args = parser.parse_args()
    print('Verified packaged adapter and labels', verify_source())
    if args.artifact:
        with ZipFile(args.artifact) as bundle:
            verify_archive(bundle, 'base/' if args.artifact.suffix == '.aab' else '')
        print('Verified archive contents', args.artifact)
