#!/usr/bin/env python3
"""Train only the LoRA weights on the local Metal device. No training telemetry."""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import random
import time
from collections import defaultdict
from pathlib import Path

import mlx.core as mx
import mlx.nn as nn
import mlx.optimizers as optim
from mlx.utils import tree_flatten
import numpy as np

from model import BASE_HASH, LABELS, PROMPT, DiagnosticTail, encode, forward_layers, load_frozen


def batches(path, tok, net, depth, count):
    buckets = defaultdict(list)
    for line in path.read_text().splitlines():
        row = json.loads(line)
        tokens = encode(tok, row['text'])
        if len(tokens) > 160:
            raise ValueError('Unexpectedly long example')
        width = ((len(tokens)+7)//8)*8
        buckets[width].append((tokens, LABELS.index(row['label'])))
    # The frozen layers do not depend on any learned parameters. Cache each
    # example once, right-padded to a narrow bucket to bound memory.
    groups = []
    for width, rows in sorted(buckets.items()):
        hidden = []
        for start in range(0, len(rows), count):
            items = rows[start:start+count]
            x = mx.array([ids + [0]*(width-len(ids)) for ids, _ in items])
            h = forward_layers(net.layers[:-depth], net.model.embed_tokens(x))
            mx.eval(h)
            hidden.append(h)
        group = (mx.concatenate(hidden), mx.array([len(t)-1 for t, _ in rows]),
                 mx.array([label for _, label in rows]))
        mx.eval(group)
        groups.append(group)
        print(f'cached {path.stem} width={width} rows={len(rows)}', flush=True)
    return groups


def split_batches(data, count, shuffle):
    order = []
    for group, (_, _, labels) in enumerate(data):
        ids = list(range(labels.size))
        if shuffle:
            random.shuffle(ids)
        for i in range(0, len(ids), count):
            order.append((group, ids[i:i+count]))
    if shuffle:
        random.shuffle(order)
    return order


def selected(data, item):
    group, indices = item
    p = mx.array(indices)
    return tuple(x[p] for x in data[group])


def loss(model, features, last, labels):
    logits = model(features, last)
    return nn.losses.cross_entropy(logits, labels, label_smoothing=0.025, reduction='mean')


def measure(model, data, batch):
    model.eval()
    result = []
    for item in split_batches(data, batch, False):
        x, last, labels = selected(data, item)
        logits = model(x, last)
        out = mx.stack([mx.sum(nn.losses.cross_entropy(logits, labels)),
                        mx.sum(mx.argmax(logits, axis=-1) == labels).astype(mx.float32)])
        result.append((*out.tolist(), labels.size))
    total, correct, num = np.array(result).sum(axis=0)
    return dict(loss=round(float(total/num), 6), correct=int(correct), total=int(num))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('lab', type=Path, help='Local base/, Q4 GGUF and corpus/ directory')
    parser.add_argument('out', type=Path)
    parser.add_argument('--init', type=Path, help='Start a new schedule from a compatible local LoRA run')
    parser.add_argument('--epochs', type=int, default=5)
    parser.add_argument('--depth', type=int, default=8)
    parser.add_argument('--rank', type=int, default=8)
    parser.add_argument('--batch', type=int, default=24)
    parser.add_argument('--seed', type=int, default=1220)
    parser.add_argument('--lr', type=float, default=0.00025)
    parser.add_argument('--scale', type=float, default=2.0)
    parser.add_argument('--dropout', type=float, default=0.05)
    parser.add_argument('--targets', default='q_proj,v_proj,o_proj')
    args = parser.parse_args()
    if not 1 <= args.depth < 28 or not 1 <= args.rank <= 64 or args.epochs < 1:
        parser.error('Invalid training dimensions')
    if not mx.metal.is_available():
        raise SystemExit('Requires local Apple Silicon GPU')
    mx.set_default_device(mx.gpu)
    mx.set_cache_limit(384 << 20)
    random.seed(args.seed)
    mx.random.seed(args.seed)
    np.random.seed(args.seed)
    started = time.monotonic()
    args.out.mkdir(exist_ok=True, parents=True)
    net, tok, codes = load_frozen(args.lab)
    print('device', mx.device_info()['device_name'], 'base sha256', BASE_HASH)
    corpus = args.lab / 'corpus'
    # No evaluation fixture is read or used for selection.
    train = batches(corpus/'train.jsonl', tok, net, args.depth, args.batch * 2)
    dev = batches(corpus/'dev.jsonl', tok, net, args.depth, args.batch * 2)
    model = DiagnosticTail(net, codes, args.depth, args.rank, args.scale, args.dropout, args.targets.split(','))
    mx.eval(model.parameters())
    del net
    mx.clear_cache()
    params = tree_flatten(model.trainable_parameters())
    if not all(name.endswith(('.lora_a', '.lora_b')) for name, _ in params):
        raise RuntimeError('A base parameter is trainable')
    stats = dict(config={k:v for k, v in vars(args).items() if not isinstance(v, Path)},
                 base_sha256=BASE_HASH, prompt_sha256=hashlib.sha256(PROMPT.encode()).hexdigest(),
                 corpus={f: hashlib.sha256((corpus/f).read_bytes()).hexdigest()
                         for f in ('train.jsonl', 'dev.jsonl')},
                 trainable=sum(p.size for _, p in params), history=[])
    if args.init is not None:
        if args.out.resolve() == args.init.resolve():
            raise ValueError('Use a separate output directory when continuing training')
        previous = json.loads((args.init/'training.json').read_text())
        if (any(previous[k] != stats[k] for k in ('base_sha256', 'prompt_sha256', 'trainable')) or
                any(previous['config'][k] != stats['config'][k] for k in ('depth', 'rank', 'targets', 'scale'))):
            raise ValueError('Incompatible parent architecture')
        init_hash = hashlib.sha256((args.init/'adapter.safetensors').read_bytes()).hexdigest()
        if previous.get('safetensors_sha256', init_hash) != init_hash:
            raise ValueError('Unexpected parent adapter digest')
        initial = mx.load(str(args.init/'adapter.safetensors'))
        previous['safetensors_sha256'] = init_hash
        if {n: v.shape for n, v in params} != {n: v.shape for n, v in initial.items()}:
            raise ValueError('Only compatible LoRA matrices are accepted')
        model.load_weights(list(initial.items()), strict=False)
        mx.eval(model.trainable_parameters())
        stats['initialized_from'] = previous
    steps = len(split_batches(train, args.batch, False)) * args.epochs
    warm = max(1, round(steps * 0.06))
    optimizer = optim.AdamW(learning_rate=args.lr, weight_decay=0.01)
    loss_grad = nn.value_and_grad(model, loss)
    dev0 = measure(model, dev, args.batch)
    stats['baseline'] = dev0
    print('before training', dev0, 'params', stats['trainable'], 'steps', steps, flush=True)
    step = 0
    best = (0, -math.inf)
    for epoch in range(1, args.epochs+1):
        model.train()
        running = 0.0
        seen = 0
        for item in split_batches(train, args.batch, True):
            step += 1
            lr = args.lr * ((step/warm) if step <= warm else
                            0.12 + 0.88*(1 + math.cos(math.pi*(step-warm)/(steps-warm))) / 2)
            optimizer.learning_rate = lr
            x, last, labels = selected(train, item)
            value, grad = loss_grad(model, x, last, labels)
            grad, norm = optim.clip_grad_norm(grad, 1.0)
            optimizer.update(model, grad)
            mx.eval(value, norm, model.trainable_parameters(), optimizer.state)
            scalar = value.item()
            if not math.isfinite(scalar) or not math.isfinite(norm.item()):
                raise RuntimeError('Non-finite optimization step')
            running += scalar*labels.size
            seen += labels.size
            if step % 30 == 0 or step <= 3:
                print(f'{epoch=} {step}/{steps} loss={running/seen:.4f} grad={norm.item():.2f} '
                      f'elapsed={time.monotonic()-started:.1f}s', flush=True)
        val = measure(model, dev, args.batch)
        entry = dict(epoch=epoch, updates=step, train_loss=round(running / seen, 6), train_cases=seen,
                     dev=val, elapsed_seconds=round(time.monotonic() - started, 1),
                     peak_mlx_mib=mx.get_peak_memory()//(1<<20))
        stats['history'].append(entry)
        print(json.dumps(entry), flush=True)
        metric = (val['correct'], -val['loss'])
        if metric > best:
            best = metric
            model.export(args.out/'advisor.gguf')
            mx.save_safetensors(str(args.out/'adapter.safetensors'), dict(tree_flatten(model.trainable_parameters())))
            stats['selected_epoch'] = epoch
            stats['safetensors_sha256'] = hashlib.sha256((args.out/'adapter.safetensors').read_bytes()).hexdigest()
            stats['adapter_sha256'] = hashlib.sha256((args.out/'advisor.gguf').read_bytes()).hexdigest()
        (args.out/'training.json').write_text(json.dumps(stats, indent=2)+'\n')


if __name__ == '__main__':
    main()
