"""Manual-commit Kafka worker for the BE-015 photo job contract.

Same delivery rules as the STT worker: one record at a time, a Redis lease per
jobId+attemptNo, the final result cached so a redelivered request republishes
it, and contract violations sent to the request DLQ without reprocessing.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
import uuid
from dataclasses import dataclass
from typing import Any

from pydantic import ValidationError

from app.config import PhotoJobSettings
from app.messaging.result_lease_store import ResultLeaseStore
from app.schemas.photo_job import (
    PHOTO_JOB_REQUEST_ADAPTER,
    PhotoJobCompletedResult,
    PhotoJobFailedResult,
    PhotoJobProcessingResult,
    PhotoJobRequestDlq,
    utc_now,
)
from app.services.photo_job_service import AnyRequest, PhotoJobService

logger = logging.getLogger(__name__)


class LeaseBusyError(Exception):
    """Another consumer currently owns the same photo job attempt lease."""


# Consecutive handling errors after which the worker reports itself unhealthy.
UNHEALTHY_AFTER_FAILURES = 5


@dataclass(frozen=True)
class PhotoJobTopics:
    request: str
    result: str
    dlq: str


class PhotoJobKafkaWorker:
    def __init__(
        self,
        *,
        consumer: Any,
        producer: Any,
        service: PhotoJobService,
        leases: ResultLeaseStore[Any],
        topics: PhotoJobTopics,
        lease_seconds: int,
        result_ttl_seconds: int,
        max_deliveries: int = 3,
        retry_delay_seconds: int = 2,
    ) -> None:
        self._consumer = consumer
        self._producer = producer
        self._service = service
        self._leases = leases
        self._topics = topics
        self._lease_seconds = lease_seconds
        self._result_ttl_seconds = result_ttl_seconds
        self._max_deliveries = max_deliveries
        self._retry_delay_seconds = retry_delay_seconds
        self._consecutive_failures = 0
        self._task: asyncio.Task[None] | None = None

    async def start(self) -> None:
        await self._producer.start()
        try:
            await self._consumer.start()
        except Exception:
            await self._producer.stop()
            raise
        self._task = asyncio.create_task(self._consume(), name="photo-job-consumer")

    async def stop(self) -> None:
        if self._task is not None:
            self._task.cancel()
            with contextlib.suppress(asyncio.CancelledError):
                await self._task
        await self._consumer.stop()
        await self._producer.stop()

    def is_running(self) -> bool:
        return self._task is not None and not self._task.done()

    def is_healthy(self) -> bool:
        return (
            self.is_running()
            and self._consecutive_failures < UNHEALTHY_AFTER_FAILURES
        )

    async def _consume(self) -> None:
        async for record in self._consumer:
            try:
                await self.handle_record(record)
                self._consecutive_failures = 0
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                if not isinstance(exc, LeaseBusyError):
                    self._consecutive_failures += 1
                    logger.exception(
                        "Photo job record handling failed topic=%s partition=%s offset=%s",
                        record.topic,
                        record.partition,
                        record.offset,
                    )
                self._consumer.seek(
                    self._topic_partition(record.topic, record.partition),
                    record.offset,
                )
                await asyncio.sleep(self._retry_delay_seconds)

    async def handle_record(self, record: Any) -> None:
        request = await self._parse_or_dlq(record)
        if request is None:
            return
        key = f"{request.jobId}:{request.attemptNo}"
        cached = await self._leases.get_result(key)
        if cached is not None:
            await self._publish(self._topics.result, request.jobId, cached)
            await self._commit(record)
            logger.info(
                "Photo job cached result republished jobId=%s attemptNo=%s status=%s",
                request.jobId,
                request.attemptNo,
                cached.status,
            )
            return

        token = uuid.uuid4().hex
        if not await self._leases.acquire(key, token, self._lease_seconds):
            raise LeaseBusyError(key)
        heartbeat = asyncio.create_task(
            self._heartbeat(key, token), name=f"photo-job-lease-{request.attemptNo}"
        )
        try:
            # Counted only while holding the lease, so a busy lease never counts.
            # A crash or OOM mid-processing still counts on the next delivery.
            deliveries = await self._leases.record_delivery(
                key, self._result_ttl_seconds
            )
            if deliveries > self._max_deliveries:
                await self._give_up(record, request, key, token)
                return
            await self._publish(
                self._topics.result,
                request.jobId,
                PhotoJobProcessingResult(
                    schemaVersion=request.schemaVersion,
                    jobId=request.jobId,
                    attemptNo=request.attemptNo,
                    stage=request.stage,
                    startedAt=utc_now(),
                ),
            )
            final: PhotoJobCompletedResult | PhotoJobFailedResult = (
                await self._service.process(request)
            )
            if not await self._leases.save_result_if_owner(
                key, token, final, self._result_ttl_seconds
            ):
                raise LeaseBusyError(key)
            await self._publish(self._topics.result, request.jobId, final)
            await self._commit(record)
            logger.info(
                "Photo job completed jobId=%s attemptNo=%s status=%s",
                request.jobId,
                request.attemptNo,
                final.status,
            )
        finally:
            heartbeat.cancel()
            with contextlib.suppress(asyncio.CancelledError):
                await heartbeat
            await self._leases.release(key, token)

    async def _give_up(
        self, record: Any, request: AnyRequest, key: str, token: str
    ) -> None:
        final = PhotoJobFailedResult(
            schemaVersion=request.schemaVersion,
            jobId=request.jobId,
            attemptNo=request.attemptNo,
            stage=request.stage,
            failCode="PHOTO_WORKER_RETRY_EXHAUSTED",
            failReason="Photo job was interrupted repeatedly and was skipped",
            retryable=True,
            failedAt=utc_now(),
        )
        if not await self._leases.save_result_if_owner(
            key, token, final, self._result_ttl_seconds
        ):
            raise LeaseBusyError(key)
        await self._publish(self._topics.result, request.jobId, final)
        await self._commit(record)
        logger.warning(
            "Photo job skipped after repeated deliveries jobId=%s attemptNo=%s",
            request.jobId,
            request.attemptNo,
        )

    async def _parse_or_dlq(self, record: Any) -> AnyRequest | None:
        try:
            key = "" if record.key is None else record.key.decode("utf-8")
            request = PHOTO_JOB_REQUEST_ADAPTER.validate_json(record.value)
            if key != request.jobId:
                raise ValueError("Kafka key must equal jobId")
        except (ValidationError, ValueError, TypeError, UnicodeDecodeError):
            safe_key = (
                "" if record.key is None
                else record.key.decode("utf-8", errors="replace")
            )
            await self._publish(
                self._topics.dlq,
                safe_key,
                PhotoJobRequestDlq(
                    sourceTopic=record.topic,
                    sourcePartition=record.partition,
                    sourceOffset=record.offset,
                    key=safe_key[:100],
                    failReason="사진 작업 요청 메시지 계약을 검증하지 못했습니다.",
                    failedAt=utc_now(),
                ),
            )
            await self._commit(record)
            logger.warning(
                "Invalid photo job request sent to DLQ topic=%s partition=%s offset=%s",
                record.topic,
                record.partition,
                record.offset,
            )
            return None
        return request

    async def _heartbeat(self, key: str, token: str) -> None:
        delay = max(1, self._lease_seconds // 3)
        while True:
            await asyncio.sleep(delay)
            if not await self._leases.extend(key, token, self._lease_seconds):
                logger.warning("Photo job lease was lost key=%s", key)
                return

    async def _publish(self, topic: str, key: str, event: Any) -> None:
        await self._producer.send_and_wait(
            topic,
            key=key.encode("utf-8"),
            value=event.model_dump_json(exclude_none=True).encode("utf-8"),
        )

    async def _commit(self, record: Any) -> None:
        partition = self._topic_partition(record.topic, record.partition)
        await self._consumer.commit({partition: record.offset + 1})

    @staticmethod
    def _topic_partition(topic: str, partition: int) -> Any:
        try:
            from aiokafka import TopicPartition
        except ImportError:  # pragma: no cover - dependency-light tests
            return (topic, partition)
        return TopicPartition(topic, partition)


def create_photo_job_kafka_clients(settings: PhotoJobSettings) -> tuple[Any, Any]:
    try:
        from aiokafka import AIOKafkaConsumer, AIOKafkaProducer
    except ImportError as exc:  # pragma: no cover - deployment dependency guard
        raise RuntimeError("Kafka client dependency is unavailable") from exc

    consumer = AIOKafkaConsumer(
        settings.request_topic,
        bootstrap_servers=settings.kafka_bootstrap_servers,
        group_id=settings.consumer_group,
        client_id=f"{settings.kafka_client_id}-consumer",
        enable_auto_commit=False,
        auto_offset_reset="earliest",
        max_poll_records=1,
        max_poll_interval_ms=settings.max_poll_interval_ms,
    )
    producer = AIOKafkaProducer(
        bootstrap_servers=settings.kafka_bootstrap_servers,
        client_id=f"{settings.kafka_client_id}-producer",
        acks="all",
    )
    return consumer, producer
