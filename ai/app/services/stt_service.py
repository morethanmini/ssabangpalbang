"""STT orchestration: private audio download, normalization, and transcription."""

from __future__ import annotations

import asyncio
import contextlib
import re
import tempfile
import threading
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path

from app.providers.audio_store import (
    AudioDecodeError,
    AudioDownloadError,
    AudioNormalizer,
    AudioNotFoundError,
    AudioStore,
)
from app.providers.stt_provider import (
    SttProvider,
    SttProviderError,
    TranscriptSegment,
    Transcription,
)
from app.schemas.stt import SttRequest
from app.services.audio_chunking import (
    AudioChunk,
    place_segments,
    plan_chunks,
    wav_duration_seconds,
    write_wav_slice,
)


class SttProcessingError(Exception):
    """Safe, contract-ready STT failure."""

    def __init__(self, code: str, reason: str, *, retryable: bool) -> None:
        super().__init__(reason)
        self.code = code
        self.reason = reason[:500]
        self.retryable = retryable


@dataclass(frozen=True)
class SttTranscript:
    """Whole-recording text plus timestamped segments (seconds, recording timeline)."""

    text: str
    segments: tuple[TranscriptSegment, ...]


class SttService:
    def __init__(
        self,
        *,
        audio_store: AudioStore,
        normalizer: AudioNormalizer,
        provider: SttProvider,
        timeout_seconds: int = 600,
        max_concurrency: int = 1,
        chunk_seconds: float = 600,
        chunk_overlap_seconds: float = 10,
        chunk_max_attempts: int = 2,
        max_audio_seconds: float = 0,
    ) -> None:
        if chunk_max_attempts < 1:
            raise ValueError("chunk_max_attempts must be >= 1")
        plan_chunks(0, chunk_seconds=chunk_seconds, overlap_seconds=chunk_overlap_seconds)
        self._audio_store = audio_store
        self._normalizer = normalizer
        self._provider = provider
        self._timeout_seconds = timeout_seconds
        self._chunk_seconds = chunk_seconds
        self._chunk_overlap_seconds = chunk_overlap_seconds
        self._chunk_max_attempts = chunk_max_attempts
        self._max_audio_seconds = max_audio_seconds
        self._closed = threading.Event()
        self._executor = ThreadPoolExecutor(
            max_workers=max_concurrency,
            thread_name_prefix="stt-worker",
        )

    async def transcribe(self, request: SttRequest) -> str:
        """Return only the recording text (kept for callers that ignore segments)."""
        return (await self.transcribe_detailed(request)).text

    async def transcribe_detailed(self, request: SttRequest) -> SttTranscript:
        """Run all blocking media/model work outside FastAPI's event loop."""
        if self._closed.is_set():
            raise SttProcessingError(
                "SERVICE_UNAVAILABLE",
                "STT service is shutting down.",
                retryable=True,
            )
        if not request.contentType.lower().startswith("audio/"):
            raise SttProcessingError(
                "UNSUPPORTED_AUDIO",
                "지원하지 않는 음성 형식입니다.",
                retryable=False,
            )

        loop = asyncio.get_running_loop()
        cancelled = threading.Event()
        future = loop.run_in_executor(
            self._executor,
            self._transcribe_sync,
            request,
            cancelled,
        )
        try:
            return await asyncio.wait_for(future, timeout=self._timeout_seconds)
        except asyncio.CancelledError:
            cancelled.set()
            with contextlib.suppress(Exception):
                await asyncio.to_thread(self._provider.abort)
            raise
        except TimeoutError as exc:
            cancelled.set()
            with contextlib.suppress(Exception):
                await asyncio.to_thread(self._provider.abort)
            raise SttProcessingError(
                "TRANSCRIPTION_TIMEOUT",
                "음성 변환 시간이 제한을 초과했습니다.",
                retryable=True,
            ) from exc
        except SttProcessingError:
            raise
        except Exception as exc:
            raise SttProcessingError(
                "INTERNAL_ERROR",
                "음성 변환 중 일시적인 오류가 발생했습니다.",
                retryable=True,
            ) from exc

    def _transcribe_sync(
        self,
        request: SttRequest,
        cancelled: threading.Event,
    ) -> SttTranscript:
        suffix = self._safe_suffix(request.objectKey)
        try:
            self._raise_if_cancelled(cancelled)
            with tempfile.TemporaryDirectory(prefix="stt-") as directory:
                workdir = Path(directory)
                source = workdir / f"source{suffix}"
                normalized = workdir / "normalized.wav"
                self._audio_store.download(request.objectKey, source)
                self._raise_if_cancelled(cancelled)
                audio_path = self._normalizer.normalize(source, normalized)
                self._raise_if_cancelled(cancelled)
                language = request.language.split("-", 1)[0].lower()
                transcript = self._transcribe_chunks(
                    audio_path, workdir, language, cancelled
                )
                if not transcript.text:
                    raise SttProcessingError(
                        "EMPTY_TRANSCRIPT",
                        "음성에서 인식 가능한 발화를 찾지 못했습니다.",
                        retryable=False,
                    )
                return transcript
        except AudioNotFoundError as exc:
            raise SttProcessingError(
                "AUDIO_NOT_FOUND",
                "음성 원본을 찾을 수 없습니다.",
                retryable=False,
            ) from exc
        except AudioDownloadError as exc:
            raise SttProcessingError(
                "AUDIO_DOWNLOAD_FAILED",
                "음성 원본을 불러오지 못했습니다.",
                retryable=True,
            ) from exc
        except AudioDecodeError as exc:
            raise SttProcessingError(
                "AUDIO_DECODE_FAILED",
                "음성 파일을 해석할 수 없습니다.",
                retryable=False,
            ) from exc
        except SttProviderError as exc:
            raise SttProcessingError(
                exc.code,
                "음성 변환 서비스를 사용할 수 없습니다.",
                retryable=exc.retryable,
            ) from exc

    def _transcribe_chunks(
        self,
        audio_path: Path,
        workdir: Path,
        language: str,
        cancelled: threading.Event,
    ) -> SttTranscript:
        """Transcribe in overlapping chunks when the WAV is longer than one chunk.

        Chunk files live in the job's temporary directory and are removed with it.
        A non-WAV normalizer output (fakes, pass-through) is transcribed in one pass.
        """
        duration = wav_duration_seconds(audio_path)
        if (
            duration is not None
            and self._max_audio_seconds > 0
            and duration > self._max_audio_seconds
        ):
            raise SttProcessingError(
                "AUDIO_TOO_LONG",
                "녹음이 허용 길이를 넘었습니다.",
                retryable=False,
            )
        if duration is None or duration <= self._chunk_seconds:
            result = self._transcribe_with_retry(audio_path, language, cancelled)
            whole = [
                TranscriptSegment(start=s.start, end=s.end, text=s.text)
                for s in result.segments
            ]
            return self._join(whole, fallback_text=result.text)

        segments: list[TranscriptSegment] = []
        previous_kept: list[TranscriptSegment] = []
        chunks = plan_chunks(
            duration,
            chunk_seconds=self._chunk_seconds,
            # Without timestamps the overlap text cannot be told apart, so cut without overlap.
            overlap_seconds=(
                self._chunk_overlap_seconds if self._provider.supports_timestamps else 0
            ),
        )
        for chunk in chunks:
            self._raise_if_cancelled(cancelled)
            chunk_path = write_wav_slice(
                audio_path,
                workdir / f"chunk-{chunk.index:04d}.wav",
                chunk.start,
                chunk.end,
            )
            try:
                result = self._transcribe_with_retry(chunk_path, language, cancelled)
            finally:
                chunk_path.unlink(missing_ok=True)
            previous_kept = self._chunk_segments(chunk, result, previous_kept)
            segments.extend(previous_kept)
        return self._join(segments, fallback_text="")

    def _transcribe_with_retry(
        self,
        audio_path: Path,
        language: str,
        cancelled: threading.Event,
    ) -> Transcription:
        attempt = 1
        while True:
            self._raise_if_cancelled(cancelled)
            try:
                return self._provider.transcribe(audio_path, language)
            except SttProviderError as exc:
                if not exc.retryable or attempt >= self._chunk_max_attempts:
                    raise
                attempt += 1

    @staticmethod
    def _chunk_segments(
        chunk: AudioChunk,
        result: Transcription,
        previous: list[TranscriptSegment],
    ) -> list[TranscriptSegment]:
        if result.segments:
            return place_segments(chunk, result.segments, previous)
        text = " ".join(result.text.split())
        if not text:
            return []
        # A provider without timestamps gets the chunk's own range as one segment.
        return [
            TranscriptSegment(
                start=chunk.keep_start,
                end=min(chunk.keep_end, chunk.end),
                text=text,
            )
        ]

    @staticmethod
    def _join(
        segments: list[TranscriptSegment],
        *,
        fallback_text: str,
    ) -> SttTranscript:
        ordered = tuple(sorted(segments, key=lambda segment: (segment.start, segment.end)))
        if ordered:
            text = " ".join(segment.text for segment in ordered)
        else:
            text = fallback_text
        return SttTranscript(text=re.sub(r"\s+", " ", text).strip(), segments=ordered)

    def _raise_if_cancelled(self, cancelled: threading.Event) -> None:
        if cancelled.is_set() or self._closed.is_set():
            raise SttProcessingError(
                "TRANSCRIPTION_ABORTED",
                "STT processing was stopped.",
                retryable=True,
            )

    @staticmethod
    def _safe_suffix(object_key: str) -> str:
        suffix = Path(object_key).suffix.lower()
        if re.fullmatch(r"\.[a-z0-9]{1,10}", suffix):
            return suffix
        return ".audio"

    def warmup(self) -> None:
        self._provider.warmup()

    def is_ready(self) -> bool:
        return self._provider.is_ready()

    def close(self) -> None:
        self._closed.set()
        self._executor.shutdown(wait=False, cancel_futures=True)
        self._provider.close()
