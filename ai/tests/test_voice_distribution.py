"""AI-008 (S15P31F104-44) voice → checklist distribution suggestions."""

from __future__ import annotations

import numpy as np
import pytest
from fastapi.testclient import TestClient

from app.services.voice_distribution import (
    DistributionItem,
    DistributionThresholds,
    TranscriptPiece,
    distribute,
    split_sentences,
)

TOPICS = ["놀이터", "경사로", "주차장"]


class KeywordEncoder:
    """Deterministic stand-in for the e5 model: one axis per topic word."""

    def _vector(self, text: str) -> np.ndarray:
        vector = np.array([1.0 if topic in text else 0.0 for topic in TOPICS] + [0.3])
        return vector / np.linalg.norm(vector)

    def encode_documents(self, contents: list[str], batch_size: int) -> np.ndarray:
        return np.array([self._vector(text) for text in contents])

    def encode_queries(self, questions: list[str], batch_size: int) -> np.ndarray:
        return np.array([self._vector(text) for text in questions])


ITEMS = [
    DistributionItem(101, "놀이터 바닥 상태"),
    DistributionItem(102, "경사로 경사 정도"),
    DistributionItem(103, "주차장 진입로"),
]
THRESHOLDS = DistributionThresholds(min_score=0.8, min_margin=0.05, max_candidates=3)


def test_split_sentences_keeps_original_character_ranges() -> None:
    text = " 놀이터 바닥이 푹신해요. 경사로가 가팔라요!  그리고 음"

    ranges = split_sentences(text)

    assert [text[s:e] for s, e in ranges] == ["놀이터 바닥이 푹신해요.", "경사로가 가팔라요!", "그리고 음"]


def test_multi_topic_segment_is_split_with_time_and_source_range() -> None:
    piece = TranscriptPiece(
        seq=3,
        text="놀이터 바닥이 푹신해요. 경사로가 가팔라요. 주차장 입구가 좁아요.",
        start_ms=10_000,
        end_ms=19_000,
    )

    spans = distribute([piece], ITEMS, KeywordEncoder(), THRESHOLDS)

    assert [s.status for s in spans] == ["SUGGESTED"] * 3
    assert [s.candidates[0].checklist_item_id for s in spans] == [101, 102, 103]
    assert all(len(s.candidates) == 1 for s in spans)
    for span in spans:
        assert span.seq == 3
        assert piece.text[span.char_start:span.char_end] == span.text
        assert span.time_estimated is True
        assert 10_000 <= span.start_ms < span.end_ms <= 19_000
    assert spans[0].start_ms == 10_000 and spans[-1].end_ms == 19_000


def test_unrelated_or_ambiguous_sentences_stay_unclassified_and_are_kept() -> None:
    pieces = [
        TranscriptPiece(0, "오늘 날씨가 좋네요.", 0, 2_000),
        TranscriptPiece(1, "놀이터 옆 주차장이에요.", 2_000, 4_000),
    ]

    spans = distribute(pieces, ITEMS, KeywordEncoder(), THRESHOLDS)

    assert [(s.text, s.status, s.candidates) for s in spans] == [
        ("오늘 날씨가 좋네요.", "UNCLASSIFIED", ()),
        ("놀이터 옆 주차장이에요.", "UNCLASSIFIED", ()),
    ]
    # One whole-segment sentence keeps the real segment time.
    assert spans[0].time_estimated is False
    assert (spans[0].start_ms, spans[0].end_ms) == (0, 2_000)


def test_no_items_or_no_timestamps_still_returns_every_sentence() -> None:
    spans = distribute(
        [TranscriptPiece(0, "놀이터가 넓어요. 주차장도 넓어요.")], [], KeywordEncoder(), THRESHOLDS
    )

    assert [s.status for s in spans] == ["UNCLASSIFIED", "UNCLASSIFIED"]
    assert all(s.start_ms is None and s.time_estimated is False for s in spans)


def test_thresholds_are_validated() -> None:
    with pytest.raises(ValueError):
        DistributionThresholds(min_score=1.5)
    with pytest.raises(ValueError):
        DistributionThresholds(max_candidates=0)


def test_route_returns_spans_with_only_requested_items(monkeypatch: pytest.MonkeyPatch) -> None:
    import app.api.voice_distribution as route
    from app.main import app

    monkeypatch.setattr(route, "get_shared_embedder_for", lambda *_: KeywordEncoder())
    monkeypatch.setenv("VOICE_DISTRIBUTION_MIN_SCORE", "0.8")
    monkeypatch.setenv("VOICE_DISTRIBUTION_MIN_MARGIN", "0.05")

    response = TestClient(app).post("/internal/v1/stt/distribution", json={
        "segments": [{"seq": 0, "startMs": 0, "endMs": 4000, "text": "놀이터 바닥이 좋아요. 날씨가 좋아요."}],
        "items": [{"checklistItemId": 101, "text": "놀이터 바닥 상태"}],
    })

    assert response.status_code == 200
    body = response.json()
    assert body["minScore"] == 0.8
    assert [(s["status"], [c["checklistItemId"] for c in s["candidates"]]) for s in body["spans"]] == [
        ("SUGGESTED", [101]),
        ("UNCLASSIFIED", []),
    ]
    assert body["spans"][0]["charStart"] == 0 and body["spans"][1]["timeEstimated"] is True


def test_route_rejects_unknown_fields_and_reports_model_failure(monkeypatch: pytest.MonkeyPatch) -> None:
    import app.api.voice_distribution as route
    from app.main import app

    client = TestClient(app)
    bad = client.post("/internal/v1/stt/distribution", json={"segments": [], "items": [], "x": 1})
    assert bad.status_code == 422

    def broken(*_):
        raise RuntimeError("model download failed")

    monkeypatch.setattr(route, "get_shared_embedder_for", broken)
    failed = client.post("/internal/v1/stt/distribution", json={
        "segments": [{"seq": 0, "text": "놀이터"}],
        "items": [{"checklistItemId": 1, "text": "놀이터"}],
    })
    assert failed.status_code == 503
    assert failed.json()["detail"]["code"] == "DISTRIBUTION_UNAVAILABLE"


def test_decimals_short_fillers_and_punctuation_only_are_not_cut_or_lost() -> None:
    text = "음... 전용 84.9제곱미터고 관리비는 25.5만원이에요. 주차는 넉넉해요"

    assert [text[s:e] for s, e in split_sentences(text)] == [
        "음... 전용 84.9제곱미터고 관리비는 25.5만원이에요.",
        "주차는 넉넉해요",
    ]
    assert [t[s:e] for t in ["..."] for s, e in split_sentences(t)] == ["..."]
    assert [t[s:e] for t in ["좋아요. 네."] for s, e in split_sentences(t)] == ["좋아요. 네."]


def test_single_item_and_lazy_model_loading() -> None:
    loads = []

    def factory():
        loads.append(1)
        return KeywordEncoder()

    assert distribute([TranscriptPiece(0, "놀이터")], [], factory, THRESHOLDS)[0].status == "UNCLASSIFIED"
    assert loads == []

    spans = distribute([TranscriptPiece(0, "놀이터 바닥")], ITEMS[:1], factory, THRESHOLDS)
    assert loads == [1]
    assert spans[0].status == "SUGGESTED"
    assert spans[0].candidates[0].checklist_item_id == 101
