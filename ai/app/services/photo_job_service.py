"""BE-015 photo job processing: AI-003 quality stage and BE-076 draft analysis.

Every outcome becomes a final result event; nothing is reported as success
unless the stage actually ran. ITEM_SUGGESTION (AI-005) links observations to
checklist candidates. OBSERVATION (AI-004) is not implemented here yet, so it
answers FAILED and the server keeps the draft usable without suggestions.
"""

from __future__ import annotations

import asyncio
import logging
from concurrent.futures import ThreadPoolExecutor

from app.providers.photo_store import (
    PhotoDownloadError,
    PhotoNotFoundError,
    PhotoStore,
    PhotoTooLargeError,
)
from app.schemas.photo_job import (
    ItemSuggestionJobRequest,
    ObservationJobRequest,
    PhotoJobCompletedResult,
    PhotoJobFailedResult,
    PhotoJobRequest,
    PhotoQualityPayload,
    utc_now,
)
from app.services.photo_item_suggestion import (
    PhotoItemSuggestionError,
    PhotoItemSuggestionService,
)
from app.services.photo_quality import (
    PhotoQualityInputError,
    assess_photo_quality,
)

logger = logging.getLogger(__name__)

SUPPORTED_CONTENT_TYPES = {"image/jpeg", "image/png", "image/webp"}

AnyRequest = PhotoJobRequest | ObservationJobRequest | ItemSuggestionJobRequest


class PhotoJobService:
    def __init__(
        self,
        *,
        store: PhotoStore,
        timeout_seconds: int,
        max_concurrency: int,
        suggestion: PhotoItemSuggestionService | None = None,
    ) -> None:
        if timeout_seconds < 1 or max_concurrency < 1:
            raise ValueError("timeout and concurrency must be positive")
        self._store = store
        self._suggestion = suggestion
        self._timeout_seconds = timeout_seconds
        self._semaphore = asyncio.Semaphore(max_concurrency)
        self._executor = ThreadPoolExecutor(
            max_workers=max_concurrency, thread_name_prefix="photo-job"
        )

    async def process(
        self, request: AnyRequest
    ) -> PhotoJobCompletedResult | PhotoJobFailedResult:
        if isinstance(request, ItemSuggestionJobRequest):
            return await self._suggest_items(request)
        if isinstance(request, ObservationJobRequest):
            return self._failed(
                request,
                "PHOTO_OBSERVATION_UNAVAILABLE",
                "Photo observation is not available on this worker",
                False,
            )
        if request.contentType.lower() not in SUPPORTED_CONTENT_TYPES:
            return self._failed(
                request, "UNSUPPORTED_MEDIA_TYPE", "Unsupported photo content type", False
            )
        await self._semaphore.acquire()
        future = asyncio.get_running_loop().run_in_executor(
            self._executor, self._run_quality_check, request
        )
        # A timed-out thread cannot be stopped, so its slot is returned only
        # when it really finishes; new work waits instead of piling up threads.
        future.add_done_callback(lambda _done: self._semaphore.release())
        try:
            return await asyncio.wait_for(
                asyncio.shield(future), timeout=self._timeout_seconds
            )
        except asyncio.TimeoutError:
            return self._failed(
                request,
                "PHOTO_QUALITY_TIMEOUT",
                "Photo quality check exceeded the time limit",
                True,
            )

    async def _suggest_items(
        self, request: ItemSuggestionJobRequest
    ) -> PhotoJobCompletedResult | PhotoJobFailedResult:
        if self._suggestion is None:
            return self._failed(
                request,
                "PHOTO_SUGGESTION_UNAVAILABLE",
                "Photo item suggestion is not configured on this worker",
                False,
            )
        try:
            payload = await asyncio.wait_for(
                self._suggestion.suggest(request), timeout=self._timeout_seconds
            )
        except asyncio.TimeoutError:
            return self._failed(
                request,
                "PHOTO_SUGGESTION_TIMEOUT",
                "Photo item suggestion exceeded the time limit",
                True,
            )
        except PhotoItemSuggestionError as exc:
            logger.warning(
                "Photo item suggestion failed jobId=%s attemptNo=%s code=%s",
                request.jobId,
                request.attemptNo,
                exc.code,
            )
            return self._failed(request, exc.code, exc.message, exc.retryable)
        except Exception:  # noqa: BLE001 - never report an unexpected error as success
            logger.exception(
                "Photo item suggestion crashed jobId=%s attemptNo=%s",
                request.jobId,
                request.attemptNo,
            )
            return self._failed(
                request, "PHOTO_PROCESSING_ERROR", "Photo item suggestion failed", True
            )
        return PhotoJobCompletedResult(
            # 2 = checklist only, 3 = with the catalog stage; answer in the version asked.
            schemaVersion=request.schemaVersion,
            jobId=request.jobId,
            attemptNo=request.attemptNo,
            stage=request.stage,
            completedAt=utc_now(),
            suggestion=payload,
        )

    def close(self) -> None:
        self._executor.shutdown(wait=False, cancel_futures=True)
        self._store.close()

    def _run_quality_check(
        self, request: PhotoJobRequest
    ) -> PhotoJobCompletedResult | PhotoJobFailedResult:
        try:
            image = self._store.download(request.objectKey)
        except PhotoNotFoundError:
            return self._failed(request, "PHOTO_NOT_FOUND", "Photo object was not found", False)
        except PhotoTooLargeError:
            return self._failed(request, "IMAGE_TOO_LARGE", "Photo exceeds the size limit", False)
        except PhotoDownloadError:
            return self._failed(request, "PHOTO_DOWNLOAD_FAILED", "Photo download failed", True)

        try:
            result = assess_photo_quality(image)
        except PhotoQualityInputError as exc:
            return self._failed(request, exc.code, "Photo could not be analysed", False)
        except Exception:  # noqa: BLE001 - never report an unexpected error as success
            logger.exception(
                "Photo quality check crashed jobId=%s attemptNo=%s",
                request.jobId,
                request.attemptNo,
            )
            return self._failed(
                request, "PHOTO_PROCESSING_ERROR", "Photo quality check failed", True
            )

        return PhotoJobCompletedResult(
            jobId=request.jobId,
            attemptNo=request.attemptNo,
            stage=request.stage,
            completedAt=utc_now(),
            quality=PhotoQualityPayload(
                verdict=result.verdict.value,
                issues=[issue.value for issue in result.issues],
                captionPolicy=result.caption_policy.value,
                criteriaVersion=result.criteria_version,
            ),
        )

    @staticmethod
    def _failed(
        request: AnyRequest, code: str, reason: str, retryable: bool
    ) -> PhotoJobFailedResult:
        return PhotoJobFailedResult(
            schemaVersion=request.schemaVersion,
            jobId=request.jobId,
            attemptNo=request.attemptNo,
            stage=request.stage,
            failCode=code,
            failReason=reason,
            retryable=retryable,
            failedAt=utc_now(),
        )
