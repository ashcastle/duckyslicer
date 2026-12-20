#!/usr/bin/env python3
"""Rebuild a local, allowlisted input cache or audit it without network access."""
from __future__ import annotations

import argparse
import concurrent.futures
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
from urllib.parse import quote

from build_corpus import DIRECT, ROOT, read

QWEN = 'https://huggingface.co/Qwen/Qwen3-0.6B/resolve/c1899de289a04d12100db370d81485cdf75e47ca/'
GGUF = 'https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/50968a4468ef4233ed78cd7c3de230dd1d61a56b/'
MODEL = 'Qwen3-0.6B-Q4_K_M.gguf'
BASE = {
    MODEL: (GGUF + MODEL, 'ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a'),
    'base/config.json': (QWEN+'config.json', '660db3b73d788119c04535e48cf9be5f55bc3100841a718637ae695b442f27dd'),
    'base/tokenizer.json': (QWEN+'tokenizer.json', 'aeb13307a71acd8fe81861d94ad54ab689df773318809eed3cbe794b4492dae4'),
    'base/LICENSE': (QWEN+'LICENSE', '832dd9e00a68dd83b3c3fb9f5588dad7dcf337a0db50f7d9483f310cd292e92e'),
}
POLICY = json.loads((ROOT/'sources.json').read_text())


def checksum(file):
    with file.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def fetch(file, url, digest, offline):
    if file.is_file() and (digest is None or checksum(file) == digest):
        return
    if offline:
        raise SystemExit(f'Missing or mismatched cached input {file}')
    file.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=file.parent) as tmp:
        target = Path(tmp)/'source'
        subprocess.run(['curl', '--proto', '=https', '--proto-redir', '=https', '--location',
                        '--max-redirs', '5', '--fail', '--silent', '--show-error',
                        '--retry', '3', '--output', str(target), url], check=True)
        if digest and checksum(target) != digest:
            raise SystemExit(f'Checksum mismatch {file}')
        target.replace(file)


def check_crossref(file, item):
    meta = json.loads(file.read_text())['message']
    url = item['doi'].lower()
    permitted = {'https://creativecommons.org/licenses/by/4.0/', 'https://creativecommons.org/licenses/by/4.0',
                 'http://creativecommons.org/licenses/by/4.0/', 'http://creativecommons.org/licenses/by/4.0'}
    if url != 'https://doi.org/' + meta['DOI'].lower() or item['license'] not in permitted:
        raise ValueError('Unexpected DOI or license for ' + url)
    if not any(row['URL'] in permitted and row.get('content-version') in ('vor', 'unspecified')
               for row in meta['license']):
        raise ValueError('Review publication permissions for ' + url)


def check_sources(lab):
    by_key = {}
    for author, project in POLICY['repositories'].items():
        for path, data in project['files'].items():
            ref = data['id']
            if ref == 'notice':
                continue
            if ref in by_key:
                raise ValueError(f'Ambiguous source {ref}')
            by_key[ref] = lab/'sources'/author/path
    refs = set()
    for name in ('evidence.tsv', 'measured.tsv', 'studies.tsv', 'faults.tsv'):
        for _, keys, _, _, _ in read(name):
            refs.update(keys.split(','))
    if not all(f'X{i}' in refs for i in DIRECT):
        raise ValueError('Direct text must have a source mapping')
    for ref in refs:
        if ref.startswith('P'):
            paper = POLICY['articles'][ref]
            check_crossref(lab/'academic'/(ref[1:]+'.json'), paper)
            continue
        part, _, line = ref.partition('@')
        prefix = part[0]
        if prefix in ('D', 'H', 'X'):
            part, line = prefix, part[1:]
        source = by_key[part].read_text(encoding='utf-8-sig').splitlines()
        if prefix == 'D':
            valid = any(x.startswith(f'### {line}. ') for x in source)
        elif prefix == 'H':
            valid = int(line) in {*range(1, 29), *range(34, 68)} and int(line) <= sum(x.startswith('# ') for x in source)
        else:
            valid = not line or 1 <= int(line) <= len(source) and bool(source[int(line)-1].strip())
        if not valid:
            raise ValueError(f'Stale source location {ref}')
    if set(POLICY['articles']) != {ref for ref in refs if ref.startswith('P')}:
        raise ValueError('Unreferenced articles')
    print(f'Checked {len(refs)} references, {len(by_key)} documents, '
          f'{len(POLICY["articles"])} article records and {len(DIRECT)} attributed symptom cells.')


def check_terms(lab):
    import polib
    source = POLICY['project_terms']
    orca = ROOT.parents[1] / source['path']
    if checksum(orca) != source['sha256']:
        raise SystemExit('Recheck terminology against the new project catalog')
    files = [orca]
    for author in ('bambulab', 'Ultimaker'):
        files.extend(lab/'sources'/author/path for path in POLICY['repositories'][author]['files'] if path.endswith('.po'))
    translated, english = set(), set()
    for file in files:
        for item in polib.pofile(str(file)):
            if item.msgstr:
                translated.add(item.msgstr)
                english.add(item.msgid.lower())
    for _, ko, en in read('settings.tsv'):
        if set(ko.split('|')) - translated or set(en.lower().split('|')) - english:
            raise ValueError(f'Review setting names {ko} / {en}')
    print('Verified short setting names against three Korean catalogs.')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('lab', type=Path)
    parser.add_argument('--offline', action='store_true', help='Require existing files. No network.')
    parser.add_argument('--sources-only', action='store_true', help='Skip model files')
    parser.add_argument('--include-teacher', action='store_true',
                        help='Also fetch the optional 2.26 GB Korean paraphrase generator')
    args = parser.parse_args()
    if args.include_teacher:
        teacher = json.loads((ROOT/'teacher.json').read_text())
        if teacher['license'] != 'apache-2.0' or not re.fullmatch('[0-9a-f]{40}', teacher['revision']):
            raise ValueError('Unexpected teacher license or revision')
        url = f'https://huggingface.co/{teacher["model"]}/resolve/{teacher["revision"]}/'
        for name, digest in teacher['files'].items():
            if name != Path(name).name:
                raise ValueError('Expected filename in teacher lock')
            fetch(args.lab/'teacher-4b'/name, url+quote(name), digest, args.offline)
    lab = args.lab
    if not args.sources_only:
        for path, (url, digest) in BASE.items():
            fetch(lab/path, url, digest, args.offline)
    files = []
    for author, project in POLICY['repositories'].items():
        if not re.fullmatch('[0-9a-f]{40}', project['commit']):
            raise ValueError('Use immutable repository revisions')
        link = f'https://raw.githubusercontent.com/{project["repo"]}/{project["commit"]}/'
        for path, data in project['files'].items():
            target = lab/'sources'/author/path
            if not target.resolve().is_relative_to((lab/'sources').resolve()):
                raise ValueError('Expected a repository-relative path')
            files.append((target, link + quote(path), data['sha256']))
    with concurrent.futures.ThreadPoolExecutor(4) as pool:
        for task in [pool.submit(fetch, file, url, digest, args.offline) for file, url, digest in files]:
            task.result()
    for key, item in POLICY['articles'].items():
        doi = item['doi'].removeprefix('https://doi.org/')
        fetch(lab/'academic'/(key[1:]+'.json'), 'https://api.crossref.org/works/'+quote(doi), None, args.offline)
    check_sources(lab)
    check_terms(lab)


if __name__ == '__main__':
    main()
