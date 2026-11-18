"""Calibrate AI-008 (S15P31F104-44) thresholds on the checklist catalog's own example notes.

Usage (from ai/): python -m app.evaluation.voice_distribution_benchmark
Downloads the RAG embedding model on first run. Result recorded in docs/API.md
("음성 기록 체크리스트 분배 제안", 2026-10-23).
A member checklist = 25 catalog items (several fixed seeds). In-set examples
should be suggested to their own item; out-of-set examples and small talk should
stay unclassified.
"""
import json
import random
from pathlib import Path

import numpy as np

from app.rag.embedder import RagEmbedder

repo = Path(__file__).resolve().parents[3]

catalog = json.loads(
    (repo / "backend/src/main/resources/data/checklist/ssabang_field_visit_checklist_raw_v3_300.json")
    .read_text(encoding="utf-8")
)["items"]
catalog = [c for c in catalog if c.get("active", True) and c.get("example")]

SMALL_TALK = [
    "오늘 날씨가 정말 좋네요.", "잠깐만요, 전화 좀 받을게요.", "여기서 사진 한 장 찍을게요.",
    "다음은 어디로 가면 되죠?", "아 배고프다 점심 뭐 먹지.", "녹음 시작합니다.",
    "음 그러니까 그게", "네 알겠습니다.", "이거 녹음 잘 되고 있나요?", "조금 쉬었다가 갈까요?",
    "우리 몇 시까지 보기로 했죠?", "아까 그 사람 누구였지.", "물 좀 마시고 올게요.",
    "다들 수고하셨습니다.", "음성 메모 끝.",
]

model = RagEmbedder("dragonkue/multilingual-e5-small-ko-v2", "cpu")


def item_text(c):
    return " ".join(x for x in (c.get("categoryTitle"), c["title"], c.get("subtitle")) if x)


in_rows, out_rows, talk_rows = [], [], []
for seed in range(5):
    rng = random.Random(seed)
    chosen = rng.sample(catalog, 25)
    chosen_codes = {c["itemCode"] for c in chosen}
    items = np.asarray(model.encode_documents([item_text(c) for c in chosen], 16))

    def score(texts):
        q = np.asarray(model.encode_queries(texts, 16))
        return q @ items.T

    ins = score([c["example"] for c in chosen])
    for i, row in enumerate(ins):
        order = np.argsort(-row)
        in_rows.append((row[order[0]], row[order[0]] - row[order[1]], order[0] == i))
    others = [c for c in catalog if c["itemCode"] not in chosen_codes]
    outs = score([c["example"] for c in rng.sample(others, 25)])
    for row in outs:
        order = np.argsort(-row)
        out_rows.append((row[order[0]], row[order[0]] - row[order[1]]))
    for row in score(SMALL_TALK):
        order = np.argsort(-row)
        talk_rows.append((row[order[0]], row[order[0]] - row[order[1]]))

in_top1 = np.mean([r[2] for r in in_rows])
print(f"in-set examples: {len(in_rows)}, top1 correct {in_top1:.2%}")
print("score percentiles (10/50/90): in-correct",
      np.percentile([r[0] for r in in_rows if r[2]], [10, 50, 90]).round(3),
      "in-wrong", np.percentile([r[0] for r in in_rows if not r[2]] or [0], [10, 50, 90]).round(3),
      "out-of-set", np.percentile([r[0] for r in out_rows], [10, 50, 90]).round(3),
      "small-talk", np.percentile([r[0] for r in talk_rows], [10, 50, 90]).round(3))
print()
print("min_score margin | suggested-correct  suggested-wrong(in)  out-of-set-suggested  small-talk-suggested")
for t in np.arange(0.54, 0.71, 0.01):
    for m in (0.0, 0.02, 0.04, 0.06):
        sc = np.mean([s >= t and g >= m and ok for s, g, ok in in_rows])
        sw = np.mean([s >= t and g >= m and not ok for s, g, ok in in_rows])
        so = np.mean([s >= t and g >= m for s, g in out_rows])
        st = np.mean([s >= t and g >= m for s, g in talk_rows])
        print(f"  {t:.2f}  {m:.2f}  | {sc:7.1%}  {sw:7.1%}  {so:7.1%}  {st:7.1%}")
