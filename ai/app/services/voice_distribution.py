"""Suggest checklist items for transcript sentences (AI-008, S15P31F104-44).

Runs entirely in-process on the CPU embedding model already used for RAG, so the
transcript never leaves the server (2026-10-23 decision). Each transcript segment
is cut into sentences; a segment that talks about several things therefore gets
one suggestion per sentence while every span keeps its character range in the
original segment. A sentence is suggested only when its best item is clearly
similar and clearly ahead of the runner-up; everything else stays UNCLASSIFIED
so no content is dropped and nothing is spread over every item by keywords.
"""

from __future__ import annotations

from dataclasses import dataclass
import re
from typing import Any, Callable, Literal, Protocol

import numpy as np

DistributionStatus = Literal["SUGGESTED", "UNCLASSIFIED"]

# A sentence ends at ?, !, full-width/ellipsis forms, a line break, or a "." that is
# not inside a number ("84.9제곱미터" stays whole).
_SENTENCE_END = re.compile(r"(?<!\d)\.(?!\d)[.?!。？！…]*|[?!。？！…]+|\n")
# Fragments with fewer letters/digits than this ("음...", "네.") are joined to the
# next sentence; "좋아요." (3 letters) stays a sentence.
_MIN_SENTENCE_LETTERS = 3


@dataclass(frozen=True)
class DistributionItem:
    checklist_item_id: int
    text: str


@dataclass(frozen=True)
class TranscriptPiece:
    seq: int
    text: str
    start_ms: int | None = None
    end_ms: int | None = None


@dataclass(frozen=True)
class Candidate:
    checklist_item_id: int
    score: float


@dataclass(frozen=True)
class DistributionSpan:
    seq: int
    char_start: int
    char_end: int
    text: str
    start_ms: int | None
    end_ms: int | None
    time_estimated: bool
    status: DistributionStatus
    candidates: tuple[Candidate, ...]


@dataclass(frozen=True)
class DistributionThresholds:
    min_score: float = 0.60
    min_margin: float = 0.02
    max_candidates: int = 3

    def __post_init__(self) -> None:
        if not 0 < self.min_score < 1:
            raise ValueError("min_score must be between 0 and 1")
        if self.min_margin < 0:
            raise ValueError("min_margin must be >= 0")
        if self.max_candidates < 1:
            raise ValueError("max_candidates must be >= 1")


class SentenceEncoder(Protocol):
    def encode_documents(self, contents: list[str], batch_size: int) -> Any: ...

    def encode_queries(self, questions: list[str], batch_size: int) -> Any: ...


def split_sentences(text: str) -> list[tuple[int, int]]:
    """Code-point ranges ``[start, end)`` of the sentences in ``text``, spaces trimmed.

    Every non-space character belongs to exactly one range, so nothing is lost:
    text made only of punctuation becomes one range, and short fragments are
    joined to the following sentence (or to the previous one at the end).
    """
    raw: list[tuple[int, int]] = []
    cursor = 0
    for match in _SENTENCE_END.finditer(text):
        raw.append((cursor, match.end()))
        cursor = match.end()
    raw.append((cursor, len(text)))

    trimmed: list[tuple[int, int]] = []
    for start, end in raw:
        while start < end and text[start].isspace():
            start += 1
        while end > start and text[end - 1].isspace():
            end -= 1
        if start < end:
            trimmed.append((start, end))

    merged: list[tuple[int, int]] = []
    pending_start: int | None = None
    for start, end in trimmed:
        if pending_start is not None:
            start = pending_start
        if sum(char.isalnum() for char in text[start:end]) < _MIN_SENTENCE_LETTERS:
            pending_start = start
            continue
        pending_start = None
        merged.append((start, end))
    if pending_start is not None:
        if merged:
            merged[-1] = (merged[-1][0], trimmed[-1][1])
        else:
            merged.append((pending_start, trimmed[-1][1]))
    return merged


def distribute(
    pieces: list[TranscriptPiece],
    items: list[DistributionItem],
    encoder: SentenceEncoder | Callable[[], SentenceEncoder],
    thresholds: DistributionThresholds = DistributionThresholds(),
    batch_size: int = 16,
) -> list[DistributionSpan]:
    spans = [span for piece in pieces for span in _sentence_spans(piece)]
    if not spans:
        return []
    if not items:
        return [_with(span, "UNCLASSIFIED", ()) for span in spans]
    if callable(encoder):
        # Lazy factory: the model is loaded only when there is something to classify.
        encoder = encoder()

    item_vectors = np.asarray(
        encoder.encode_documents([item.text for item in items], batch_size)
    )
    sentence_vectors = np.asarray(
        encoder.encode_queries([span.text for span in spans], batch_size)
    )
    # Vectors are L2-normalized by the embedder, so the dot product is cosine.
    scores = sentence_vectors @ item_vectors.T

    result: list[DistributionSpan] = []
    for span, row in zip(spans, scores):
        order = np.argsort(-row)
        best = float(row[order[0]])
        runner_up = float(row[order[1]]) if len(order) > 1 else -1.0
        if best < thresholds.min_score or best - runner_up < thresholds.min_margin:
            result.append(_with(span, "UNCLASSIFIED", ()))
            continue
        candidates = tuple(
            Candidate(items[index].checklist_item_id, round(float(row[index]), 4))
            for index in order[: thresholds.max_candidates]
            if float(row[index]) >= thresholds.min_score
        )
        result.append(_with(span, "SUGGESTED", candidates))
    return result


def _sentence_spans(piece: TranscriptPiece) -> list[DistributionSpan]:
    ranges = split_sentences(piece.text)
    if not ranges:
        return []
    whole = len(ranges) == 1 and ranges[0] == (0, len(piece.text))
    has_time = piece.start_ms is not None and piece.end_ms is not None
    spans: list[DistributionSpan] = []
    for start, end in ranges:
        if has_time and not whole:
            # Sentence times inside one segment are shared out by character position.
            length = max(1, len(piece.text))
            duration = piece.end_ms - piece.start_ms
            start_ms = piece.start_ms + duration * start // length
            end_ms = piece.start_ms + duration * end // length
        else:
            start_ms, end_ms = piece.start_ms, piece.end_ms
        spans.append(DistributionSpan(
            seq=piece.seq,
            char_start=start,
            char_end=end,
            text=piece.text[start:end],
            start_ms=start_ms,
            end_ms=end_ms,
            time_estimated=has_time and not whole,
            status="UNCLASSIFIED",
            candidates=(),
        ))
    return spans


def _with(
    span: DistributionSpan,
    status: DistributionStatus,
    candidates: tuple[Candidate, ...],
) -> DistributionSpan:
    return DistributionSpan(
        seq=span.seq,
        char_start=span.char_start,
        char_end=span.char_end,
        text=span.text,
        start_ms=span.start_ms,
        end_ms=span.end_ms,
        time_estimated=span.time_estimated,
        status=status,
        candidates=candidates,
    )
