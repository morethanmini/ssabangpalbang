"""AI-007 (S15P31F104-43) long-audio splitting and timestamped segments."""

from __future__ import annotations

import io
import json
import wave
from pathlib import Path

import pytest
from pydantic import ValidationError

from app.providers.audio_store import FakeAudioStore, PassthroughAudioNormalizer
from app.providers.stt_provider import (
    SttProvider,
    SttProviderError,
    TranscriptSegment,
    TranscriptWord,
    Transcription,
)
from app.services.stt_segments import to_contract_segments
from app.schemas.stt import SttDoneResult, SttRequest
from app.services.audio_chunking import (
    AudioChunk,
    place_segments,
    plan_chunks,
    wav_duration_seconds,
    write_wav_slice,
)
from app.services.stt_service import SttProcessingError, SttService

RATE = 16_000


def wav_bytes(seconds: float) -> bytes:
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as writer:
        writer.setnchannels(1)
        writer.setsampwidth(2)
        writer.setframerate(RATE)
        writer.writeframes(b"\x00\x00" * int(seconds * RATE))
    return buffer.getvalue()


def request_payload() -> SttRequest:
    return SttRequest.model_validate({
        "schemaVersion": 1,
        "sttId": "stt-long",
        "attemptNo": 1,
        "audioFileId": 90,
        "objectKey": "field-visit/stt/7/90.wav",
        "contentType": "audio/wav",
        "language": "ko-KR",
    })


# Utterances on the recording timeline (seconds). One sits on each chunk cut.
SCRIPT = [
    (2.0, 6.0, "현관 앞 복도가 넓어요."),
    (55.0, 61.0, "경계에 걸친 문장입니다."),
    (80.0, 84.0, "주차장 입구가 가깝습니다."),
    (95.0, 115.0, "겹친 구간보다 긴 경계 문장입니다."),
    (140.0, 144.0, "마지막 문장입니다."),
]


def words_of(start: float, end: float, text: str) -> list[TranscriptWord]:
    tokens = text.split()
    width = (end - start) / len(tokens)
    return [
        TranscriptWord(start + i * width, start + (i + 1) * width, token)
        for i, token in enumerate(tokens)
    ]


class ScriptedProvider(SttProvider):
    """Returns SCRIPT words audible in each chunk, relative to that chunk."""

    supports_timestamps = True

    def __init__(self, chunks: list[AudioChunk], failures: dict[int, list[SttProviderError]] | None = None):
        self.chunks = chunks
        self.failures = failures or {}
        self.calls: list[int] = []
        self.paths: list[Path] = []
        self._next = 0

    def transcribe(self, audio_path: Path, language: str) -> Transcription:
        index = self._next
        self.calls.append(index)
        self.paths.append(audio_path)
        pending = self.failures.get(index)
        if pending:
            raise pending.pop(0)
        self._next += 1
        chunk = self.chunks[index]
        duration = wav_duration_seconds(audio_path)
        assert duration == pytest.approx(chunk.end - chunk.start, abs=0.01)
        length = chunk.end - chunk.start
        # Like a real recognizer, only audible words are reported; a word on the cut
        # is clamped to the chunk.
        segments = []
        for start, end, text in SCRIPT:
            heard = [
                TranscriptWord(
                    max(0.0, w.start - chunk.start), min(length, w.end - chunk.start), w.text
                )
                for w in words_of(start, end, text)
                if w.start < chunk.end and w.end > chunk.start
            ]
            if heard:
                segments.append(TranscriptSegment(
                    heard[0].start, heard[-1].end, " ".join(w.text for w in heard), tuple(heard)
                ))
        return Transcription(text=" ".join(s.text for s in segments), segments=tuple(segments))


def service_for(provider: SttProvider, **kwargs) -> SttService:
    return SttService(
        audio_store=FakeAudioStore(payload=wav_bytes(150)),
        normalizer=PassthroughAudioNormalizer(),
        provider=provider,
        timeout_seconds=10,
        chunk_seconds=60,
        chunk_overlap_seconds=10,
        **kwargs,
    )


def test_plan_chunks_covers_recording_once_with_overlap() -> None:
    chunks = plan_chunks(150, chunk_seconds=60, overlap_seconds=10)

    assert [(c.start, c.end) for c in chunks] == [(0, 60), (50, 110), (100, 150)]
    assert chunks[0].keep_start == 0
    assert chunks[-1].keep_end == 150
    for previous, current in zip(chunks, chunks[1:]):
        assert previous.keep_end == current.keep_start
    assert plan_chunks(30, chunk_seconds=60, overlap_seconds=10) == [
        AudioChunk(0, 0.0, 30, 0.0, 30)
    ]


def test_plan_chunks_rejects_overlap_of_half_chunk_or_more() -> None:
    with pytest.raises(ValueError):
        plan_chunks(100, chunk_seconds=60, overlap_seconds=30)


def test_place_segments_shifts_to_recording_time_and_drops_overlap_copies() -> None:
    chunk = AudioChunk(1, 50, 110, 55, 105)

    placed = place_segments(chunk, (
        TranscriptSegment(1, 3, "앞 겹침"),        # 51~53, midpoint 52 < 55
        TranscriptSegment(10, 14, "가운데"),       # 60~64
        TranscriptSegment(56, 59, "뒤 겹침"),      # 106~109, midpoint 107.5 >= 105
        TranscriptSegment(20, 22, "   "),
    ))

    assert placed == [TranscriptSegment(60, 64, "가운데")]


def test_words_on_a_cut_are_kept_once_and_not_lost() -> None:
    # Reviewer case: chunk 0 hears 570~600 cut, chunk 1 hears 590~620.
    first = AudioChunk(0, 0, 600, 0, 595)
    second = AudioChunk(1, 590, 1200, 595, 1200)
    sentence = words_of(570, 620, "가 나 다 라 마 바 사 아 자 차")
    heard_first = tuple(w for w in sentence if w.start < 600)
    heard_second = tuple(
        TranscriptWord(max(0.0, w.start - 590), w.end - 590, w.text)
        for w in sentence if w.end > 590
    )

    kept = place_segments(first, (TranscriptSegment(570, 600, "", heard_first),))
    kept += place_segments(second, (TranscriptSegment(0, 30, "", heard_second),), kept)

    assert " ".join(s.text for s in kept) == "가 나 다 라 마 바 사 아 자 차"


def test_plan_chunks_folds_a_tiny_last_chunk() -> None:
    chunks = plan_chunks(1200.5, chunk_seconds=600, overlap_seconds=0)

    assert [(c.start, c.end) for c in chunks] == [(0, 600), (600, 1200.5)]


def test_place_segments_drops_long_utterance_already_kept_by_previous_chunk() -> None:
    chunk = AudioChunk(1, 50, 110, 55, 105)
    previous = [TranscriptSegment(45, 60, "긴 문장 앞부분")]

    placed = place_segments(chunk, (TranscriptSegment(0, 12, "긴 문장 뒷부분"),), previous)

    assert placed == []


def test_write_wav_slice_keeps_format(tmp_path: Path) -> None:
    source = tmp_path / "full.wav"
    source.write_bytes(wav_bytes(10))

    sliced = write_wav_slice(source, tmp_path / "part.wav", 2.5, 7.5)

    assert wav_duration_seconds(sliced) == pytest.approx(5.0)
    assert wav_duration_seconds(tmp_path / "missing.wav") is None


@pytest.mark.asyncio
async def test_long_audio_is_split_in_order_without_boundary_duplicates() -> None:
    provider = ScriptedProvider(plan_chunks(150, chunk_seconds=60, overlap_seconds=10))
    service = service_for(provider)
    try:
        transcript = await service.transcribe_detailed(request_payload())
    finally:
        service.close()

    assert provider.calls == [0, 1, 2]
    # Every word once, in order, nothing lost on a cut.
    assert transcript.text == " ".join(text for _, _, text in SCRIPT)
    starts = [s.start for s in transcript.segments]
    assert starts == sorted(starts)
    assert transcript.segments[0] == TranscriptSegment(2.0, 6.0, "현관 앞 복도가 넓어요.")
    # The 20 s utterance is longer than the overlap: chunk 1 keeps its words before
    # 105 s, chunk 2 the rest.
    long_parts = [s for s in transcript.segments if 95 <= s.start < 115]
    assert " ".join(s.text for s in long_parts) == "겹친 구간보다 긴 경계 문장입니다."
    assert long_parts[0].start == 95.0 and long_parts[-1].end == 115.0


@pytest.mark.asyncio
async def test_short_audio_is_one_pass_and_keeps_segments() -> None:
    class OnePass(SttProvider):
        calls = 0

        def transcribe(self, audio_path: Path, language: str) -> Transcription:
            OnePass.calls += 1
            segment = TranscriptSegment(0.5, 2.0, "짧은 녹음")
            return Transcription(text="짧은 녹음", segments=(segment,))

    service = SttService(
        audio_store=FakeAudioStore(payload=wav_bytes(20)),
        normalizer=PassthroughAudioNormalizer(),
        provider=OnePass(),
        timeout_seconds=10,
        chunk_seconds=60,
        chunk_overlap_seconds=10,
    )
    try:
        transcript = await service.transcribe_detailed(request_payload())
        text = await service.transcribe(request_payload())
    finally:
        service.close()

    assert OnePass.calls == 2
    assert transcript.segments == (TranscriptSegment(0.5, 2.0, "짧은 녹음"),)
    assert text == "짧은 녹음"


@pytest.mark.asyncio
async def test_retryable_chunk_failure_is_retried_only_for_that_chunk() -> None:
    chunks = plan_chunks(150, chunk_seconds=60, overlap_seconds=10)
    provider = ScriptedProvider(chunks, failures={1: [SttProviderError("busy", code="GPU_BUSY")]})
    service = service_for(provider, chunk_max_attempts=2)
    try:
        transcript = await service.transcribe_detailed(request_payload())
    finally:
        service.close()

    assert provider.calls == [0, 1, 1, 2]
    assert transcript.text == " ".join(text for _, _, text in SCRIPT)


@pytest.mark.asyncio
async def test_chunk_failing_after_retries_fails_the_job_and_removes_temp_audio() -> None:
    chunks = plan_chunks(150, chunk_seconds=60, overlap_seconds=10)
    provider = ScriptedProvider(chunks, failures={
        2: [SttProviderError("busy", code="GPU_BUSY"), SttProviderError("busy", code="GPU_BUSY")],
    })
    service = service_for(provider, chunk_max_attempts=2)
    try:
        with pytest.raises(SttProcessingError) as caught:
            await service.transcribe_detailed(request_payload())
    finally:
        service.close()

    assert caught.value.code == "GPU_BUSY"
    assert caught.value.retryable is True
    assert provider.calls == [0, 1, 2, 2]
    assert provider.paths and all(not path.exists() for path in provider.paths)
    assert all(not path.parent.exists() for path in provider.paths)


@pytest.mark.asyncio
async def test_non_retryable_chunk_failure_is_not_retried() -> None:
    chunks = plan_chunks(150, chunk_seconds=60, overlap_seconds=10)
    provider = ScriptedProvider(chunks, failures={
        0: [SttProviderError("bad", code="UNSUPPORTED_AUDIO", retryable=False)],
    })
    service = service_for(provider, chunk_max_attempts=3)
    try:
        with pytest.raises(SttProcessingError) as caught:
            await service.transcribe_detailed(request_payload())
    finally:
        service.close()

    assert caught.value.retryable is False
    assert provider.calls == [0]


@pytest.mark.asyncio
async def test_provider_without_timestamps_gets_one_segment_per_chunk() -> None:
    class TextOnly(SttProvider):
        def transcribe(self, audio_path: Path, language: str) -> Transcription:
            return Transcription(text=" 구간  문장 ")

    service = SttService(
        audio_store=FakeAudioStore(payload=wav_bytes(150)),
        normalizer=PassthroughAudioNormalizer(),
        provider=TextOnly(),
        timeout_seconds=10,
        chunk_seconds=60,
        chunk_overlap_seconds=10,
    )
    try:
        transcript = await service.transcribe_detailed(request_payload())
    finally:
        service.close()

    # No timestamps → cut without overlap, so no chunk repeats another's audio.
    assert [(s.start, s.end) for s in transcript.segments] == [(0, 60), (60, 120), (120, 150)]
    assert transcript.text == "구간 문장 구간 문장 구간 문장"


def test_done_result_segments_are_optional_and_validated() -> None:
    base = {
        "sttId": "stt-long",
        "attemptNo": 1,
        "textContent": "문장",
        "completedAt": "2026-10-23T05:00:00Z",
    }

    without = SttDoneResult.model_validate(base)
    assert "segments" not in json.loads(without.model_dump_json(exclude_none=True))

    with_segments = SttDoneResult.model_validate({
        **base,
        "segments": [{"startMs": 0, "endMs": 1500, "text": " 문장 "}],
    })
    assert with_segments.segments[0].text == "문장"

    with pytest.raises(ValidationError):
        SttDoneResult.model_validate({**base, "segments": [{"startMs": 900, "endMs": 100, "text": "x"}]})


def test_chunk_settings_are_validated(monkeypatch: pytest.MonkeyPatch) -> None:
    from app.config import SttSettings

    monkeypatch.setenv("STT_PROVIDER", "fake")
    monkeypatch.setenv("STT_CHUNK_SECONDS", "60")
    monkeypatch.setenv("STT_CHUNK_OVERLAP_SECONDS", "30")
    with pytest.raises(ValueError, match="STT_CHUNK_OVERLAP_SECONDS"):
        SttSettings.from_env()

    monkeypatch.setenv("STT_CHUNK_OVERLAP_SECONDS", "5")
    monkeypatch.setenv("STT_EMIT_SEGMENTS", "true")
    settings = SttSettings.from_env()
    assert settings.chunk_seconds == 60
    assert settings.emit_segments is True



def test_contract_segments_are_clamped_split_and_capped() -> None:
    long_text = " ".join(["가나다라마"] * 700)  # 4199 chars
    segments = to_contract_segments((
        TranscriptSegment(-0.4, -1.0, "음수 시각"),
        TranscriptSegment(10.0, 70.0, long_text),
    ))

    assert segments[0].startMs == 0 and segments[0].endMs == 0
    long_parts = segments[1:]
    assert len(long_parts) == 3
    assert all(len(part.text) <= 2000 for part in long_parts)
    assert " ".join(part.text for part in long_parts) == long_text
    assert long_parts[0].startMs == 10_000 and long_parts[-1].endMs == 70_000
    assert [p.startMs for p in long_parts] == sorted(p.startMs for p in long_parts)

    too_many = tuple(TranscriptSegment(i, i + 0.5, "말") for i in range(5001))
    assert to_contract_segments(too_many) is None


@pytest.mark.asyncio
async def test_recording_over_the_limit_fails_without_retry() -> None:
    provider = ScriptedProvider(plan_chunks(150, chunk_seconds=60, overlap_seconds=10))
    service = service_for(provider, max_audio_seconds=120)
    try:
        with pytest.raises(SttProcessingError) as caught:
            await service.transcribe_detailed(request_payload())
    finally:
        service.close()

    assert caught.value.code == "AUDIO_TOO_LONG"
    assert caught.value.retryable is False
    assert provider.calls == []


def test_contract_fixture_with_segments_is_valid() -> None:
    fixture = Path(__file__).resolve().parents[2] / "contracts" / "ai-007" / "stt_done_segments.json"

    result = SttDoneResult.model_validate_json(fixture.read_text(encoding="utf-8"))

    assert [segment.startMs for segment in result.segments] == [1200, 6100]
