#!/usr/bin/env python3
"""Fit the small Korean lexical correction on unaugmented training samples only."""
from __future__ import annotations

import argparse
from collections import Counter
import hashlib
import json
import math
from pathlib import Path
import re
import struct
import unicodedata

ROOT = Path(__file__).resolve().parent
LABELS = (ROOT/'issue_ids.txt').read_text().splitlines()
MAGIC = b'KOG1'
MIN_COUNT = 4
REGULARIZATION = 0.2
MULTIPLIER = 4.5
MIN_BONUS = -1.2
MAX_BONUS = 1.8


BOUNDARY = re.compile(r'(?:괜찮(?:은데|고|아요)|멀쩡(?:한데|하고)|정상(?:인데|이고|입니다만|이라)|(?:은|는|도)\s*정상|문제\s*없(?:는데|고)|해결(?:했고|했는데|하고)|잡았(?:고|는데)|아니라|아니고|말고|상관없(?:이|고)|충분(?:한데|해서|하고)|잘\s*(?!안|못)[가-힣]{1,6}(?:는데|고)|근데|그런데|하지만|반면에)\s*,?\s*')
FOLLOW_UP = re.compile(r'^(?:이거|이건|왜|어떻|어떡|설정|무엇|뭘|어떤|방법|해결|고치|알려|고쳐|수정|원인)')


def relevant_clause(text):
    tail = BOUNDARY.split(text)[-1].strip()
    if len(re.findall('[가-힣]', tail)) < 6 or FOLLOW_UP.search(tail):
        return text
    return tail


def korean(text):
    return bool(re.search('[가-힣]', text))


def features(text):
    # Use the same BMP key and Korean decomposition on Android.
    compact = ''.join(ch for ch in unicodedata.normalize('NFKC', text).lower()
                      if ord(ch) < 65536 and (ch.isalpha() or ch.isdecimal()))
    parts = unicodedata.normalize('NFD', compact)
    return {s[i:i+n] for s, widths in ((compact, (1, 2, 3, 4)), (parts, (4, 5, 6)))
            for n in widths for i in range(len(s)+1-n)}


def fit(input_file, output):
    import numpy as np
    import scipy.sparse as sp
    from scipy.sparse.linalg import lsmr
    rows = [json.loads(x) for x in input_file.read_text().splitlines()]
    seeds = [r for r in rows if not r['augmented'] and korean(r['text'])]
    terms = [features(r['text']) for r in seeds]
    counts = Counter(g for row in terms for g in row)
    index = {g: i for i, g in enumerate(sorted(g for g, n in counts.items() if n >= MIN_COUNT))}
    idf = np.array([math.log((len(terms)+1)/(counts[g]+1))**.6 for g in index])
    coords = [(i, index[g]) for i, row in enumerate(terms) for g in sorted(row) if g in index]
    a, b = map(np.array, zip(*coords))
    x = sp.csr_matrix((idf[b], (a, b)), shape=(len(terms), len(index)))
    x = sp.diags(1/np.sqrt(.0001+x.power(2).sum(1).A1)) @ x
    y = np.eye(len(LABELS))[[LABELS.index(row['label']) for row in seeds]]
    coeff = np.stack([lsmr(x, col, damp=math.sqrt(REGULARIZATION), atol=1e-6, btol=1e-6,
                           maxiter=60)[0] for col in y.T], axis=1)
    if not np.isfinite(coeff).all():
        raise RuntimeError('Invalid coefficients')
    names = ','.join(LABELS).encode()
    data = bytearray(MAGIC + struct.pack('>H', len(names)) + names)
    data += struct.pack('>Ifff', len(index), MULTIPLIER, MIN_BONUS, MAX_BONUS)
    for g, j in index.items():
        token = g.encode('utf-8')
        scale = max(abs(coeff[j])) / 127
        w = (np.rint(coeff[j]/scale) if scale else coeff[j]).astype(np.int8)
        data += bytes([len(token)]) + token + struct.pack('>ff', idf[j], scale) + w.tobytes()
    output.write_bytes(data)
    info = dict(seeds=len(seeds), features=len(index), min_count=MIN_COUNT, ridge=REGULARIZATION,
                scale=MULTIPLIER, bounds=[MIN_BONUS, MAX_BONUS], bytes=len(data),
                training_sha256=hashlib.sha256(input_file.read_bytes()).hexdigest(),
                sha256=hashlib.sha256(data).hexdigest())
    output.with_suffix('.json').write_text(json.dumps(info, indent=2)+'\n')
    print(info)


class KoreanSignals:
    """Portable reference for the Android signal calculation."""
    def __init__(self, path):
        with path.open('rb') as f:
            if f.read(4) != MAGIC or f.read(int.from_bytes(f.read(2), 'big')).decode() != ','.join(LABELS):
                raise ValueError('Wrong Korean label order')
            n, self.factor, self.low, self.high = struct.unpack('>Ifff', f.read(16))
            self.rows = {}
            for _ in range(n):
                key = f.read(f.read(1)[0]).decode()
                idf, scale = struct.unpack('>ff', f.read(8))
                self.rows[key] = (idf, scale, struct.unpack('b'*len(LABELS), f.read(len(LABELS))))
            if len(self.rows) != n or f.read(1):
                raise ValueError('Corrupt Korean signals')

    def apply(self, text, logits):
        if not korean(text):
            return logits
        out = [0.] * len(LABELS)
        norm = .0001
        for key in sorted(features(relevant_clause(text))):
            if key not in self.rows:
                continue
            weight, scale, param = self.rows[key]
            norm += weight * weight
            for j, w in enumerate(param):
                out[j] += w * weight * scale
        mult = self.factor / math.sqrt(norm)
        return [value + min(self.high, max(self.low, x * mult)) for value, x in zip(logits, out)]


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('corpus', type=Path, help='Directory containing train.jsonl')
    parser.add_argument('out', type=Path, help='Selected training run')
    args = parser.parse_args()
    fit(args.corpus/'train.jsonl', args.out/'korean.bin')
