"""Local Qwen3-0.6B adapter training and deployment conversion. No Hub client."""
from __future__ import annotations

import hashlib
import json
from pathlib import Path

import gguf
import mlx.core as mx
import mlx.nn as nn
from mlx.utils import tree_flatten
from mlx_lm.models.qwen3 import Model, ModelArgs
from mlx_lm.tuner.lora import LoRALinear
import numpy as np
from tokenizers import Tokenizer

ROOT = Path(__file__).resolve().parent
PROMPT = (ROOT.parents[1] / 'android/app/src/main/res/raw/diagnosis.txt').read_text().rstrip('\n')
LABELS = (ROOT / 'issue_ids.txt').read_text().splitlines()
BASE_FILE = 'Qwen3-0.6B-Q4_K_M.gguf'
BASE_HASH = 'ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a'
TOKENIZER_HASH = 'aeb13307a71acd8fe81861d94ad54ab689df773318809eed3cbe794b4492dae4'
CONFIG_HASH = '660db3b73d788119c04535e48cf9be5f55bc3100841a718637ae695b442f27dd'
PROJECTIONS = {'q_proj': 'attn_q', 'v_proj': 'attn_v', 'o_proj': 'attn_output', 'k_proj': 'attn_k'}
FROZEN_MAP = {
    'ffn_up': 'mlp.up_proj', 'ffn_gate': 'mlp.gate_proj', 'ffn_down': 'mlp.down_proj',
    'attn_norm': 'input_layernorm', 'ffn_norm': 'post_attention_layernorm',
    'attn_q_norm': 'self_attn.q_norm', 'attn_k_norm': 'self_attn.k_norm',
    **{key: 'self_attn.' + name for name, key in PROJECTIONS.items()},
}


def checked(path, digest):
    with path.open('rb') as f:
        if hashlib.file_digest(f, 'sha256').hexdigest() != digest:
            raise ValueError(f'Unexpected file content: {path}')
    return path


def as_mlx(name):
    if name == 'token_embd.weight':
        return 'model.embed_tokens.weight'
    if name == 'output_norm.weight':
        return 'model.norm.weight'
    prefix, number, kind, parameter = name.split('.')
    if prefix != 'blk' or parameter != 'weight':
        raise ValueError(name)
    return f'model.layers.{int(number)}.{FROZEN_MAP[kind]}.weight'


def load_frozen(folder: Path):
    # Dequantize the actual end-user Q4_K_M weights, including the tied Q6_K
    # token table. Only low-rank matrices train. There is no base-weight merge.
    config = json.loads(checked(folder/'base/config.json', CONFIG_HASH).read_text())
    tokenizer = Tokenizer.from_file(str(checked(folder/'base/tokenizer.json', TOKENIZER_HASH)))
    network = Model(ModelArgs.from_dict(config))
    reader = gguf.GGUFReader(checked(folder/BASE_FILE, BASE_HASH))
    weights = []
    for tensor in reader.tensors:
        shape = tuple(reversed(tuple(map(int, tensor.shape))))
        if len(shape) == 1:
            values = mx.array(tensor.data, dtype=mx.float16)
        else:
            # Avoid allocating several copies of the entire token matrix.
            array = np.empty(shape, dtype=np.float16)
            for pos in range(0, shape[0], 2048):
                part = tensor.data[pos:pos+2048]
                array[pos:pos+len(part)] = gguf.dequantize(part, tensor.tensor_type)
            values = mx.array(array)
        weights.append((as_mlx(tensor.name), values))
    network.load_weights(weights, strict=True)
    network.freeze()
    network.eval()
    mx.eval(network.parameters())
    codes = [tokenizer.encode(label, add_special_tokens=False).ids for label in LABELS]
    if len({item[0] for item in codes if len(item) == 1}) != len(LABELS):
        raise ValueError('Labels must each correspond to one distinct vocabulary token')
    ids = mx.array([item[0] for item in codes])
    return network, tokenizer, ids


def encode(tokenizer, text):
    return tokenizer.encode(PROMPT.replace('{{symptom}}', text), add_special_tokens=False).ids


def forward_layers(layers, hidden):
    for layer in layers:
        hidden = layer(hidden, mask='causal')
    return hidden


class DiagnosticTail(nn.Module):
    def __init__(self, network, ids, depth, rank, scale, dropout, targets):
        super().__init__()
        self.layers = network.layers[-depth:]
        self.norm = network.model.norm
        self.output = network.model.embed_tokens.weight[ids]
        self.freeze()
        for layer in self.layers:
            for name in targets:
                base = getattr(layer.self_attn, name)
                adapt = LoRALinear.from_base(base, r=rank, scale=scale, dropout=dropout)
                setattr(layer.self_attn, name, adapt)
        self.scale = scale
        self.rank = rank
        self.start = len(network.layers) - depth

    def __call__(self, hidden, last):
        # Causal mask with padding on the right. Read exactly the final real
        # position, not the last padded column. Only the 24 valid logits exist.
        h = forward_layers(self.layers, hidden)
        final = h[mx.arange(h.shape[0]), last]
        return (self.norm(final) @ self.output.T).astype(mx.float32)

    def export(self, destination):
        # qwen3 uses the same q, v and output projection layouts in llama.cpp
        # and MLX. Export the matrices in the GGUF / PEFT orientation.
        writer = gguf.GGUFWriter(destination, 'qwen3')
        writer.add_type(gguf.GGUFType.ADAPTER)
        writer.add_string(gguf.Keys.Adapter.TYPE, 'lora')
        writer.add_float32(gguf.Keys.Adapter.LORA_ALPHA, float(self.rank * self.scale))
        writer.add_name('DuckySlicer FDM symptom advisor')
        writer.add_string('duckyslicer.base_sha256', BASE_HASH)
        writer.add_string('duckyslicer.labels', ','.join(LABELS))
        writer.add_string('duckyslicer.prompt_sha256', hashlib.sha256(PROMPT.encode()).hexdigest())
        params = sorted(tree_flatten(self.trainable_parameters()))
        if not params:
            raise ValueError('No adapter parameters')
        for key, value in params:
            block, idx, attn, target, part = key.split('.')
            if block != 'layers' or attn != 'self_attn' or part not in ('lora_a', 'lora_b'):
                raise ValueError(key)
            name = f'blk.{self.start + int(idx)}.{PROJECTIONS[target]}.weight.{part}'
            weight = np.ascontiguousarray(np.asarray(value.T.astype(mx.float16)))
            if not np.isfinite(weight).all():
                raise ValueError('Nonfinite adapter')
            writer.add_tensor(name, weight)
        writer.write_header_to_file()
        writer.write_kv_data_to_file()
        writer.write_tensors_to_file()
        writer.close()


if __name__ == '__main__':
    import sys
    p = Path(sys.argv[1])
    net, tok, code_ids = load_frozen(p)
    example = encode(tok, 'mm 단위로 출력하고 싶어요')
    x = mx.array([example])
    h = forward_layers(net.layers[:-8], net.model.embed_tokens(x))
    tail = DiagnosticTail(net, code_ids, 8, 8, 2.0, 0., ['q_proj', 'v_proj', 'o_proj'])
    tail.eval()
    scores = tail(h, mx.array([len(example)-1]))
    mx.eval(scores)
    print('params', sum(x.size for _, x in tree_flatten(tail.trainable_parameters())), 'tokens', len(example))
    print('scores', ' '.join(f'{float(n):.3f}' for n in scores[0].tolist()))
    print('peak', mx.get_peak_memory() // (1 << 20), 'MiB')
    tail.export(p/'identity-check.gguf')
