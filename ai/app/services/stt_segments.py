"""Make STT segments fit the result contract before they are published (AI-007).

A DONE result that fails validation would never be published, so the worker would
keep re-transcribing the same record. Segments are therefore clamped and split
here, and when they still cannot fit, the DONE goes out without segments (the
full ``textContent`` is never dropped).
"""

from __future__ import annotations

import logging

from pydantic import ValidationError

from app.providers.stt_provider import TranscriptSegment
from app.schemas.stt import SttSegment

logger = logging.getLogger(__name__)

MAX_SEGMENTS = 5000
MAX_SEGMENT_TEXT = 2000
# Stay well under Kafka's default 1 MB message size together with textContent.
MAX_SEGMENT_BYTES = 400_000


def to_contract_segments(segments: tuple[TranscriptSegment, ...]) -> list[SttSegment] | None:
    pieces: list[tuple[int, int, str]] = []
    for segment in segments:
        text = " ".join(segment.text.split())
        if not text:
            continue
        start_ms = max(0, int(round(segment.start * 1000)))
        end_ms = max(start_ms, int(round(segment.end * 1000)))
        pieces.extend(_split(start_ms, end_ms, text))
    pieces.sort(key=lambda piece: (piece[0], piece[1]))

    if len(pieces) > MAX_SEGMENTS:
        logger.warning("STT segments omitted: count=%d exceeds %d", len(pieces), MAX_SEGMENTS)
        return None
    total_bytes = sum(len(text.encode("utf-8")) for _, _, text in pieces)
    if total_bytes > MAX_SEGMENT_BYTES:
        logger.warning("STT segments omitted: %d bytes exceeds %d", total_bytes, MAX_SEGMENT_BYTES)
        return None
    try:
        return [SttSegment(startMs=start, endMs=end, text=text) for start, end, text in pieces]
    except ValidationError:
        logger.warning("STT segments omitted: contract validation failed")
        return None


def _split(start_ms: int, end_ms: int, text: str) -> list[tuple[int, int, str]]:
    """Cut text longer than the contract limit at spaces; time is shared by length."""
    if len(text) <= MAX_SEGMENT_TEXT:
        return [(start_ms, end_ms, text)]
    parts: list[str] = []
    rest = text
    while len(rest) > MAX_SEGMENT_TEXT:
        cut = rest.rfind(" ", 0, MAX_SEGMENT_TEXT + 1)
        if cut <= 0:
            cut = MAX_SEGMENT_TEXT
        parts.append(rest[:cut].strip())
        rest = rest[cut:].strip()
    if rest:
        parts.append(rest)

    total = sum(len(part) for part in parts)
    pieces: list[tuple[int, int, str]] = []
    cursor = start_ms
    consumed = 0
    for index, part in enumerate(parts):
        consumed += len(part)
        piece_end = end_ms if index == len(parts) - 1 else start_ms + (end_ms - start_ms) * consumed // total
        pieces.append((cursor, max(cursor, piece_end), part))
        cursor = max(cursor, piece_end)
    return pieces
