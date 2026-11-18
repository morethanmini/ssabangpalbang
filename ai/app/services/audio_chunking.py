"""Long-audio splitting for STT (AI-007, S15P31F104-43).

Normalized audio is 16 kHz mono PCM WAV, so chunks are cut with the standard
``wave`` module. Adjacent chunks overlap and the overlap is split in the middle:
each chunk owns ``[keep_start, keep_end)`` of the recording.

With word timestamps (faster-whisper), every word is kept only by the chunk that
owns its midpoint. A word is far shorter than half the overlap, so the owning
chunk always heard it whole: nothing is stored twice and nothing is lost on the
cut. Without word timestamps the segment midpoint decides, and a segment that
mostly overlaps one the previous chunk already kept is dropped.
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
import wave

from app.providers.stt_provider import TranscriptSegment, TranscriptWord

# A last chunk shorter than this is folded into the previous one.
_MIN_LAST_CHUNK_SECONDS = 1.0


@dataclass(frozen=True)
class AudioChunk:
    index: int
    start: float
    end: float
    keep_start: float
    keep_end: float

    def owns(self, start: float, end: float) -> bool:
        midpoint = (start + end) / 2
        if self.keep_start <= midpoint < self.keep_end:
            return True
        # The last chunk also owns a segment that ends exactly at the recording end.
        return midpoint == self.keep_end == self.end


def wav_duration_seconds(path: Path) -> float | None:
    """Return the WAV duration, or None when the file is not a readable WAV."""
    try:
        with wave.open(str(path), "rb") as reader:
            rate = reader.getframerate()
            if rate <= 0:
                return None
            return reader.getnframes() / rate
    except (wave.Error, EOFError, OSError):
        return None


def plan_chunks(
    duration: float,
    *,
    chunk_seconds: float,
    overlap_seconds: float,
) -> list[AudioChunk]:
    """Split ``[0, duration)`` into overlapping chunks of about ``chunk_seconds``."""
    if chunk_seconds <= 0:
        raise ValueError("chunk_seconds must be positive")
    if overlap_seconds < 0 or overlap_seconds * 2 >= chunk_seconds:
        raise ValueError("overlap_seconds must be >= 0 and < chunk_seconds / 2")
    if duration <= chunk_seconds:
        return [AudioChunk(0, 0.0, duration, 0.0, duration)]

    step = chunk_seconds - overlap_seconds
    starts: list[float] = []
    start = 0.0
    while True:
        starts.append(start)
        if start + chunk_seconds >= duration:
            break
        start += step
    if len(starts) > 1 and duration - starts[-1] - overlap_seconds < _MIN_LAST_CHUNK_SECONDS:
        # The last chunk would add almost no new audio; let the previous one run to the end.
        starts.pop()

    chunks: list[AudioChunk] = []
    half = overlap_seconds / 2
    last = len(starts) - 1
    for index, chunk_start in enumerate(starts):
        chunk_end = duration if index == last else min(chunk_start + chunk_seconds, duration)
        keep_start = 0.0 if index == 0 else chunk_start + half
        keep_end = duration if index == last else starts[index + 1] + half
        chunks.append(AudioChunk(index, chunk_start, chunk_end, keep_start, keep_end))
    return chunks


def write_wav_slice(source: Path, destination: Path, start: float, end: float) -> Path:
    """Copy ``[start, end)`` seconds of a PCM WAV into a new WAV file."""
    with wave.open(str(source), "rb") as reader:
        rate = reader.getframerate()
        first = max(0, int(round(start * rate)))
        last = min(reader.getnframes(), int(round(end * rate)))
        reader.setpos(first)
        frames = reader.readframes(max(0, last - first))
        with wave.open(str(destination), "wb") as writer:
            writer.setnchannels(reader.getnchannels())
            writer.setsampwidth(reader.getsampwidth())
            writer.setframerate(rate)
            writer.writeframes(frames)
    return destination


def place_segments(
    chunk: AudioChunk,
    segments: tuple[TranscriptSegment, ...],
    previous: list[TranscriptSegment] | None = None,
) -> list[TranscriptSegment]:
    """Shift chunk-relative segments to the recording timeline and drop overlap copies.

    ``previous`` is what the previous chunk kept; it is only consulted for segments
    without word timestamps.
    """
    kept_before = previous or []
    placed: list[TranscriptSegment] = []
    for segment in segments:
        if segment.words:
            owned = _owned_words(chunk, segment.words)
            if owned:
                placed.append(TranscriptSegment(
                    start=owned[0].start,
                    end=owned[-1].end,
                    text=" ".join(word.text for word in owned),
                ))
            continue
        text = " ".join(segment.text.split())
        if not text:
            continue
        start, end = _shift(chunk, segment.start, segment.end)
        if not chunk.owns(start, end):
            continue
        candidate = TranscriptSegment(start=start, end=end, text=text)
        if not any(_mostly_overlaps(candidate, kept) for kept in kept_before):
            placed.append(candidate)
    return placed


def _owned_words(
    chunk: AudioChunk,
    words: tuple[TranscriptWord, ...],
) -> list[TranscriptWord]:
    owned: list[TranscriptWord] = []
    for word in words:
        text = " ".join(word.text.split())
        if not text:
            continue
        start, end = _shift(chunk, word.start, word.end)
        if chunk.owns(start, end):
            owned.append(TranscriptWord(start=start, end=end, text=text))
    return owned


def _shift(chunk: AudioChunk, start: float, end: float) -> tuple[float, float]:
    shifted_start = min(chunk.start + max(0.0, start), chunk.end)
    shifted_end = max(shifted_start, min(chunk.start + end, chunk.end))
    return shifted_start, shifted_end


def _mostly_overlaps(a: TranscriptSegment, b: TranscriptSegment) -> bool:
    shared = min(a.end, b.end) - max(a.start, b.start)
    shorter = min(a.end - a.start, b.end - b.start)
    return shared > 0 and shorter > 0 and shared * 2 > shorter
