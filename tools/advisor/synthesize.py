#!/usr/bin/env python3
"""Optional local Korean paraphrase generator. Outputs are candidates only, outside the source tree."""
import argparse
import hashlib
import json
from pathlib import Path
import random

ROOT = Path(__file__).resolve().parent
TEACHER = 'mlx-community/Qwen3-4B-Instruct-2507-4bit'
REV = '50d427756c6b1b2fe0c0a10f67fbda1fc8e82c1b'
TARGETS = """출력을 시작하자마자 재료가 바닥 판에 제대로 붙지 않음
떨어진 두 부분 사이를 거미줄 같은 가느다란 플라스틱 실이 연결함
베드에 닿아 있는 맨 아래 한두 층만 옆으로 퍼져 치수가 큼
완성한 부품이 힘없이 부러지거나 쌓인 층이 서로 분리됨
글자나 모서리를 지난 다음 옆 벽에 같은 형상이 흐리게 반복되거나 물결이 생김
허공으로 한쪽만 돌출되거나 바깥으로 경사진 부분의 밑이 처짐
양끝에만 기둥이 있는 수평 다리 부분의 가운데가 아래로 늘어짐
맨 위 수평 덮개가 충분히 덮이지 않아 안쪽 격자가 보이거나 구멍이 남
완성 후 임시 받침대가 본체에 붙어 도저히 떼어지지 않음
완만한 경사와 둥근 부분에서 층마다 계단이 보이고 매끈하지 않음
같은 모델을 좀 더 짧은 시간에 인쇄하고 싶음
재료 사용량을 줄여 소모되는 필라멘트 비용을 아끼고 싶음
노즐에서 재료가 끊기거나 너무 적게 나오거나 아예 안 나옴
쌓다가 특정 높이에서 위쪽 전체가 좌우 또는 앞뒤 방향으로 밀림
프린터 연결이나 파일 등 소프트웨어 사용 질문으로 인쇄 품질과 관계없음
재료가 너무 많이 나와 줄이 서로 겹쳐 밀려 솟고 빽빽해짐
매 층 시작과 끝이 만나는 점들이 세로로 이어지며 외벽에 자국이 남음
위치를 바꾸러 지나가는 노즐이 출력물 표면을 긁거나 부딪힘
부품을 조립할 때 크기가 안 맞거나 측정한 길이나 구멍 지름이 설계와 다름
얇은 부분이나 가는 글씨가 슬라이싱 미리보기에서 사라짐
겉면 여러 곳에 불규칙하게 뾰루지 같은 작은 덩어리들이 나타남
첫 층은 잘 붙었지만 출력 중 나중에 바닥 모서리나 가장자리가 위로 휘고 뜸
작고 뾰족한 부분을 빠르게 쌓을 때 식지 않아 끝 모양이 뭉개짐
임시 지지대를 뗀 다음 닿았던 아래쪽 면이 늘어지고 울퉁불퉁함""".splitlines()

STYLES = """3D 프린터를 막 산 사람이 전문용어를 하나도 모른 채 눈에 보이는 것만 말하듯
친구한테 메신저로 보내는 짧은 반말로, 각 문장은 띄어쓰기 포함 15글자 이하
동호회에 증상을 설명하며 질문하듯. 일상에서 흔히 쓰는 물건이나 부품 한 가지를 예시로
출력 전후가 어떻게 달라졌는지 두 절을 이어서 구체적으로
짧고 아주 구어체로 줄임말도 섞어서 ㅋㅋ ㅜㅜ 같은 감탄사를 가끔 쓰면서
실제로 겪은 설계자 말투로 부품이나 구조, 위치를 들어 25자 전후로
프린터 기종이나 재료 이름은 영어로 한 번만 섞고 나머지는 한국어로 일상적인 질문
원인은 모르는 상황에서 눈으로 보고 만져본 특징을 비유해서 묘사
불편한 점을 말하고 앱 설정에서 뭘 손봐야 할지 궁금해하는 말투
고장 신고에 쓰는 명사형이나 음슴체로, 7~14자 정도의 짧은 표현
이 현상이 언제, 어디서 보이는지에 초점을 맞춰 일상어로 쓰되 전문 용어는 피하기
출력 경험이 많은 사용자가 짧은 용어 또는 영문 약어를 일부 섞어 질문""".splitlines()


def prompts():
    labels = (ROOT/'issue_ids.txt').read_text().splitlines()
    assert len(labels) == len(TARGETS)
    samples = {key: [] for key in labels}
    for file in ('evidence.tsv', 'measured.tsv'):
        for line in (ROOT/file).read_text().splitlines():
            label, _, _, ko, _ = line.split('\t')
            samples[label].append(ko)
    rng = random.Random(782)
    for i, style in enumerate(STYLES):
        for key, topic in zip(labels, TARGETS):
            seed = rng.choice(samples[key])
            yield dict(issue=key, style=i, seed=seed, prompt=(
                'FDM 3D 프린팅을 하는 한국 사용자들이 아래 한 가지 상황을 표현할 법한 '
                '새로운 문장을 6개 써 주세요.\n상황: ' + topic + '\n참고 예시: ' + seed +
                '\n말투: ' + style + '\n각각 독립적으로 읽어도 상황이 드러나게 하세요. '
                '주어, 어휘, 어순을 다양하게 바꾸세요. 해결책, 다른 증상, 답변, 번호, 따옴표, '
                '머리말 없이 한 줄에 한 문장씩 한국어 6줄만 출력하세요.'))


def main():
    import mlx.core as mx
    from mlx_lm import load
    from mlx_lm.generate import batch_generate
    from mlx_lm.sample_utils import make_sampler
    parser = argparse.ArgumentParser()
    parser.add_argument('lab', type=Path)
    parser.add_argument('--limit', type=int)
    parser.add_argument('--out', default='candidates.jsonl')
    args = parser.parse_args()
    path = args.lab/'teacher-4b'
    with (path/'model.safetensors').open('rb') as f:
        if hashlib.file_digest(f, 'sha256').hexdigest() != '2a73c6c248601ab904e035548abd8e6abb65ea27dcb5f342fb0a8910eb44173f':
            raise ValueError('Unexpected teacher weights')
    mx.random.seed(782)
    model, tokenizer = load(path)
    jobs = list(prompts())[:args.limit]
    step = 16
    with (args.lab/args.out).open('x', encoding='utf-8') as out:
        for first in range(0, len(jobs), step):
            batch = jobs[first:first + step]
            tokens = [tokenizer.apply_chat_template([dict(role='user', content=j['prompt'])],
                                                     tokenize=True, add_generation_prompt=True,
                                                     return_dict=False) for j in batch]
            answer = batch_generate(model, tokenizer, tokens, max_tokens=225, verbose=False,
                                    sampler=make_sampler(temp=.8, top_p=.9, top_k=40),
                                    prefill_batch_size=step, completion_batch_size=step)
            for job, text in zip(batch, answer.texts):
                out.write(json.dumps(dict(**job, result=text), ensure_ascii=False) + '\n')
            out.flush()
            print('prompts', first+len(batch), 'of', len(jobs), flush=True)


if __name__ == '__main__':
    main()
