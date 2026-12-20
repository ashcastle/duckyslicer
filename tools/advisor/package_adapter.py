#!/usr/bin/env python3
"""Place a selected, evaluated adapter and offline attribution in the app."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil

ROOT = Path(__file__).resolve().parent
APP = ROOT.parents[1] / 'android/app/src/main'
STORAGE = APP / 'java/com/ashcastle/duckyslicer/AdvisorStorage.kt'


def sha256(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def notices(lab, stats, hashes):
    sources = json.loads((ROOT/'sources.json').read_text())
    # The additional fault references belong only to the expanded comparison corpus.
    if 'faults.tsv' not in hashes:
        sources['repositories'].pop('joanna-', None)
        sources['articles'].pop('P103', None)
    text = [
        'DuckySlicer · On-device print advisor',
        'Qwen Team, Alibaba Cloud — Qwen3-0.6B, Apache License 2.0\n'
        'https://huggingface.co/Qwen/Qwen3-0.6B/tree/c1899de289a04d12100db370d81485cdf75e47ca\n'
        'Unsloth — Q4_K_M conversion, Apache License 2.0\n'
        'https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/tree/50968a4468ef4233ed78cd7c3de230dd1d61a56b\n'
        'The unchanged base is optional. DuckySlicer provides a separate, locally trained '
        'LoRA for restricted symptom classification. It cannot generate commands.\n'
        'Base SHA-256 ' + stats['base_sha256'] + '\nLoRA SHA-256 ' + stats['adapter_sha256'],
        'Runtime — llama.cpp, ggml-org and contributors, MIT\n'
        'https://github.com/ggml-org/llama.cpp/tree/7b923e60af99239b876f33c192b736623ab573cf\n'
        'See the app’s third-party licenses for the runtime license.',
    ]
    if 'synthetic-ko.tsv' in hashes:
        text.append(
            'Korean training paraphrases · local generation and selection\n'
            'Qwen Team · Qwen3-4B-Instruct-2507, Apache License 2.0\n'
            'https://huggingface.co/Qwen/Qwen3-4B-Instruct-2507\n'
            'MLX Community 4-bit conversion used only during data preparation\n'
            'https://huggingface.co/mlx-community/Qwen3-4B-Instruct-2507-4bit/tree/'
            '50d427756c6b1b2fe0c0a10f67fbda1fc8e82c1b\n'
            'No teacher model is distributed with DuckySlicer.')
    text += [
        'Corpus provenance\n'
        'Original Korean and English examples, including synthetic variations. Technical checks are '
        'interpreted by the app. No user prompts, photos, individual print histories or forum posts. '
        'Source references do not imply endorsement.\n'
        'Creative Commons Attribution 4.0 International\nhttps://creativecommons.org/licenses/by/4.0/',
    ]
    for source in sources['repositories'].values():
        link = 'https://github.com/' + source['repo'] + '/tree/' + source['commit']
        text.append(source['repo'] + ' — ' + source['license'] + '\n' + source['credit'] + '\n' +
                    source['use'] + '\n' + link)
    text += [
        'Tinmans Tuning Guide · Diagnostic Matrix\n'
        'https://github.com/Tinman-FP/tinmans-tuning-guide/blob/018857a8247e389369780cd74ad6ff78fd54c0dc/guide/diagnostic-matrix.md\n'
        'Selected first-column text only. DuckySlicer assigned common issue IDs and added context, '
        'questions and spelling variants. No photographs, diagrams or third-party test models.',
        (lab/'sources/Tinman-FP/LICENSE').read_text().strip(),
        sources['project_terms']['credit'] + '\nhttps://github.com/OrcaSlicer/OrcaSlicer',
        'Research references · CC BY 4.0\nThe authors’ findings informed original examples. '
        'No paper text, charts, figures or third-party content were included in the training set.',
    ]
    for item in sources['articles'].values():
        text.append(item['title'] + ' (' + str(item['publication_year']) + ')\n' +
                    ', '.join(item['authors']) + '\n' + item['doi'])
    text.extend([(lab/'sources/dougbrion/LICENSE').read_text().strip(),
                 (lab/'base/LICENSE').read_text().strip()])
    return '\n\n'.join(text) + '\n'


def notes():
    sources = json.loads((ROOT/'sources.json').read_text())
    documents = {}
    guide_names = {
        'Tinman-FP/tinmans-tuning-guide': 'Tinmans Tuning Guide',
        'Ghostkeeper/SettingsGuide': 'Settings Guide for Cura',
        'Klipper3d/klipper': 'Klipper Documentation',
    }
    for source in sources['repositories'].values():
        for file, meta in source['files'].items():
            title = guide_names.get(source['repo'], source['repo'])
            documents[meta['id']] = (title, 'https://github.com/' + source['repo'] +
                                       '/blob/' + source['commit'] + '/' + file)
    entries = {}
    for line in (ROOT/'notes.tsv').read_text().splitlines():
        issue, ref, detail, ko, en = line.split('\t')
        name, _, num = ref.partition('@')
        if name.startswith('P'):
            paper = sources['articles'][name]
            title, url = paper['title'], paper['doi']
        else:
            title, url = documents[name]
            if num:
                url += '#L' + num
        if issue in entries:
            raise ValueError(f'Duplicate note {issue}')
        entries[issue] = dict(ko=ko, en=en, title=title, url=url,
                              example=detail if detail not in ('Study', 'Guide') else '')
    if set(entries) != set((ROOT/'issue_ids.txt').read_text().splitlines()) - {'other'}:
        raise ValueError('Missing or invalid issue source')
    return json.dumps(entries, ensure_ascii=False, indent=2) + '\n'


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('lab', type=Path)
    parser.add_argument('selected', type=Path)
    args = parser.parse_args()
    adapter = args.selected/'advisor.gguf'
    metadata = args.selected/'training.json'
    stats = json.loads(metadata.read_text())
    digest = sha256(adapter)
    storage = STORAGE.read_text()
    if digest != stats['adapter_sha256'] or stats['base_sha256'] not in storage:
        raise SystemExit('Incompatible adapter or base')
    prompt = (APP/'res/raw/diagnosis.txt').read_text().rstrip().encode()
    if hashlib.sha256(prompt).hexdigest() != stats['prompt_sha256'] or stats['prompt_sha256'] not in storage:
        raise SystemExit('Prompt mismatch')
    archive = args.selected/'inputs'
    manifest = (archive if archive.is_dir() else args.lab/'corpus')/'manifest.json'
    hashes = json.loads(manifest.read_text())['sha256']
    for name, value in hashes.items():
        if name.endswith(('.tsv', '.txt')) and sha256(ROOT/name) != value:
            raise SystemExit(f'Changed training source {name}')
    if any(hashes[k] != v or sha256(manifest.parent/k) != v for k, v in stats['corpus'].items()):
        raise SystemExit('Not the selected training corpus')
    updated, count = re.subn(r'const val ADAPTER_DIGEST = "[a-f0-9]{64}"',
                             f'const val ADAPTER_DIGEST = "{digest}"', storage)
    if count != 1:
        raise SystemExit('Missing adapter digest constant')
    signals = args.selected/'korean.bin'
    signals_info = args.selected/'korean.json'
    lexicon = json.loads(signals_info.read_text())
    if sha256(signals) != lexicon['sha256'] or lexicon['training_sha256'] != hashes['train.jsonl']:
        raise SystemExit('Wrong Korean calibration file')
    updated, count = re.subn(r'const val SIGNALS_DIGEST = "[a-f0-9]{64}"',
                             f'const val SIGNALS_DIGEST = "{lexicon["sha256"]}"', updated)
    if count != 1:
        raise SystemExit('Missing Korean calibration digest constant')
    folder = APP/'assets/advisor'
    folder.mkdir(parents=True, exist_ok=True)
    credit = notices(args.lab, stats, hashes)
    (folder/'SOURCES.txt').write_text(credit)
    (folder/'notes.json').write_text(notes())
    shutil.copyfile(adapter, folder/'advisor.gguf')
    shutil.copyfile(signals, folder/'korean.bin')
    shutil.copyfile(signals_info, ROOT/'korean.json')
    shutil.copyfile(metadata, ROOT/'training.json')
    shutil.copyfile(manifest, ROOT/'corpus.json')
    STORAGE.write_text(updated)
    print('Packaged', adapter.stat().st_size, 'bytes', digest)


if __name__ == '__main__':
    main()
