"""Lifecycle owner for the BE-015 photo job Kafka worker."""

from __future__ import annotations

import contextlib
import logging

from app.config import PhotoJobSettings
from app.messaging.kafka_photo_job import (
    PhotoJobKafkaWorker,
    PhotoJobTopics,
    create_photo_job_kafka_clients,
)
from app.messaging.result_lease_store import RedisResultLeaseStore
from app.prompts.photo_item_suggestion import CATALOG_RESPONSE_SCHEMA
from app.prompts.photo_item_suggestion import RESPONSE_SCHEMA as SUGGESTION_SCHEMA
from app.providers.llm_provider import create_llm_provider
from app.providers.photo_store import MediaGatewayPhotoStore
from app.schemas.photo_job import PHOTO_JOB_FINAL_RESULT_ADAPTER
from app.services.photo_item_suggestion import PhotoItemSuggestionService
from app.services.photo_job_service import PhotoJobService

logger = logging.getLogger(__name__)

# Share of PHOTO_JOB_TIMEOUT_SECONDS the catalog stage (2nd LLM call) may use.
CATALOG_TIME_SHARE = 0.4
# Measured 2026-11-06 (gemini-3.5-flash, 6 observations, 25 + 275 candidates, 3 runs each):
# default thinking spent ~97% of the time thinking (stage 1: 223 answer tokens, 3,447
# thinking tokens), took 22-31 s and once timed out stage 1 at the 20 s read limit;
# "low" took 6.0-7.6 s with the same suggestions and no timeout.
PHOTO_SUGGESTION_THINKING_LEVEL = "low"


class PhotoJobRuntime:
    def __init__(
        self,
        *,
        worker: PhotoJobKafkaWorker,
        service: PhotoJobService,
        leases: RedisResultLeaseStore,
    ) -> None:
        self._worker = worker
        self._service = service
        self._leases = leases

    async def start(self) -> None:
        try:
            await self._leases.ping()
            await self._worker.start()
        except BaseException:
            with contextlib.suppress(BaseException):
                await self._worker.stop()
            with contextlib.suppress(BaseException):
                await self._leases.close()
            self._service.close()
            raise
        logger.info("Photo job Kafka runtime started")

    async def stop(self) -> None:
        try:
            await self._worker.stop()
        finally:
            try:
                await self._leases.close()
            finally:
                self._service.close()
        logger.info("Photo job Kafka runtime stopped")

    def is_healthy(self) -> bool:
        return self._worker.is_healthy()


def create_photo_job_runtime(settings: PhotoJobSettings) -> PhotoJobRuntime:
    service = PhotoJobService(
        store=MediaGatewayPhotoStore(
            base_url=settings.media_gateway_base_url,
            internal_token=settings.media_gateway_internal_token,
            gateway_timeout_seconds=settings.media_gateway_timeout_seconds,
            download_timeout_seconds=settings.media_download_timeout_seconds,
        ),
        timeout_seconds=settings.timeout_seconds,
        max_concurrency=settings.max_concurrency,
        # PHOTO_SUGGESTION_AI_* overrides the shared AI_* provider settings. The catalog
        # stage uses the same model with its own response schema (itemCode instead of
        # checklistItemId) and gets part of the job time limit, so a slow catalog call
        # still leaves time to report the checklist suggestions.
        # Gemini thinks low here (PHOTO_SUGGESTION_AI_THINKING_LEVEL overrides): see
        # PHOTO_SUGGESTION_THINKING_LEVEL.
        suggestion=PhotoItemSuggestionService(
            create_llm_provider(
                SUGGESTION_SCHEMA,
                purpose="PHOTO_SUGGESTION",
                thinking_level=PHOTO_SUGGESTION_THINKING_LEVEL,
            ),
            create_llm_provider(
                CATALOG_RESPONSE_SCHEMA,
                purpose="PHOTO_SUGGESTION",
                thinking_level=PHOTO_SUGGESTION_THINKING_LEVEL,
            ),
            catalog_timeout_seconds=settings.timeout_seconds * CATALOG_TIME_SHARE,
            total_timeout_seconds=settings.timeout_seconds,
        ),
    )
    leases = RedisResultLeaseStore(
        adapter=PHOTO_JOB_FINAL_RESULT_ADAPTER,
        host=settings.redis_host,
        port=settings.redis_port,
        password=settings.redis_password,
        prefix=settings.redis_key_prefix,
    )
    consumer, producer = create_photo_job_kafka_clients(settings)
    worker = PhotoJobKafkaWorker(
        consumer=consumer,
        producer=producer,
        service=service,
        leases=leases,
        topics=PhotoJobTopics(
            request=settings.request_topic,
            result=settings.result_topic,
            dlq=settings.dlq_topic,
        ),
        lease_seconds=settings.redis_lease_seconds,
        result_ttl_seconds=settings.redis_result_ttl_seconds,
        max_deliveries=settings.max_deliveries,
        retry_delay_seconds=settings.retry_delay_seconds,
    )
    return PhotoJobRuntime(worker=worker, service=service, leases=leases)
