"""BE-015 photo job worker tests: raw JSON, manual commits, idempotent attempts."""

from __future__ import annotations

import io
import json
import random
from dataclasses import dataclass

import pytest
from PIL import Image, ImageFilter

from app.config import PhotoJobSettings
from app.evaluation.photo_quality_benchmark import synthetic_scene
from app.messaging.kafka_photo_job import (
    LeaseBusyError,
    PhotoJobKafkaWorker,
    PhotoJobTopics,
)
from app.messaging.result_lease_store import InMemoryResultLeaseStore
from app.providers.photo_store import (
    FakePhotoStore,
    PhotoDownloadError,
    PhotoNotFoundError,
    PhotoStore,
)
from app.schemas.photo_job import PhotoJobRequest
from app.services.photo_job_service import PhotoJobService

REQUEST_TOPIC = "field-visit.photo-job.request.v1"
RESULT_TOPIC = "field-visit.photo-job.result.v1"
DLQ_TOPIC = "field-visit.photo-job.request.dlq.v1"


@dataclass
class _Record:
    topic: str
    partition: int
    offset: int
    key: bytes | None
    value: bytes


class _Producer:
    def __init__(self, actions: list[tuple]) -> None:
        self.actions = actions

    async def send_and_wait(self, topic: str, *, key: bytes, value: bytes) -> None:
        self.actions.append(("send", topic, key, value))


class _Consumer:
    def __init__(self, actions: list[tuple]) -> None:
        self.actions = actions

    async def commit(self, offsets) -> None:
        self.actions.append(("commit", offsets))


class _FailingStore(PhotoStore):
    def __init__(self, error: Exception) -> None:
        self.error = error

    def download(self, object_key: str) -> bytes:
        raise self.error


class _LeaseLosingStore(InMemoryResultLeaseStore):
    async def save_result_if_owner(self, key, token, result, ttl_seconds) -> bool:
        return False


def _jpeg(blur: float = 0.0) -> bytes:
    image = synthetic_scene(random.Random(3), (1600, 1200))
    if blur:
        image = image.filter(ImageFilter.GaussianBlur(blur))
    buffer = io.BytesIO()
    image.save(buffer, format="JPEG", quality=90)
    return buffer.getvalue()


def _record(value: dict | None = None, *, key: bytes = b"pjob-1") -> _Record:
    payload = value or {
        "schemaVersion": 1,
        "jobId": "pjob-1",
        "attemptNo": 1,
        "stage": "QUALITY_CHECK",
        "photoFileId": 300,
        "objectKey": "field-photo/7/300.jpg",
        "contentType": "image/jpeg",
    }
    return _Record(
        topic=REQUEST_TOPIC,
        partition=0,
        offset=42,
        key=key,
        value=json.dumps(payload).encode("utf-8"),
    )


def _worker(store: PhotoStore, leases=None):
    actions: list[tuple] = []
    service = PhotoJobService(store=store, timeout_seconds=5, max_concurrency=1)
    worker = PhotoJobKafkaWorker(
        consumer=_Consumer(actions),
        producer=_Producer(actions),
        service=service,
        leases=leases or InMemoryResultLeaseStore(),
        topics=PhotoJobTopics(request=REQUEST_TOPIC, result=RESULT_TOPIC, dlq=DLQ_TOPIC),
        lease_seconds=30,
        result_ttl_seconds=300,
    )
    return worker, actions


def _sent(actions: list[tuple]) -> list[tuple[str, dict]]:
    return [
        (action[1], json.loads(action[3].decode("utf-8")))
        for action in actions
        if action[0] == "send"
    ]


@pytest.mark.asyncio
async def test_sharp_photo_publishes_processing_then_completed_before_commit() -> None:
    store = FakePhotoStore(_jpeg())
    worker, actions = _worker(store)

    await worker.handle_record(_record())

    events = _sent(actions)
    assert [event["status"] for _, event in events] == ["PROCESSING", "COMPLETED"]
    completed = events[1][1]
    assert completed["jobId"] == "pjob-1"
    assert completed["attemptNo"] == 1
    assert completed["quality"] == {
        "verdict": "OK",
        "issues": [],
        "captionPolicy": "NORMAL",
        "criteriaVersion": "photo-quality-v1",
    }
    assert actions[-1][0] == "commit"
    assert actions[1][0] == "send"


@pytest.mark.asyncio
async def test_blurry_photo_recommends_retake_with_uncertain_caption() -> None:
    worker, actions = _worker(FakePhotoStore(_jpeg(blur=5)))

    await worker.handle_record(_record())

    completed = _sent(actions)[-1][1]
    assert completed["quality"]["verdict"] == "RETAKE_RECOMMENDED"
    assert completed["quality"]["issues"] == ["BLURRY"]
    assert completed["quality"]["captionPolicy"] == "UNCERTAIN_ONLY"


@pytest.mark.asyncio
async def test_redelivered_attempt_republishes_cached_result_without_downloading() -> None:
    store = FakePhotoStore(_jpeg())
    worker, actions = _worker(store)

    await worker.handle_record(_record())
    await worker.handle_record(_record())

    statuses = [event["status"] for _, event in _sent(actions)]
    assert statuses == ["PROCESSING", "COMPLETED", "COMPLETED"]
    assert store.download_count == 1
    assert [action[0] for action in actions].count("commit") == 2


@pytest.mark.parametrize(
    ("error", "code", "retryable"),
    [
        (PhotoNotFoundError("gone"), "PHOTO_NOT_FOUND", False),
        (PhotoDownloadError("timeout"), "PHOTO_DOWNLOAD_FAILED", True),
    ],
)
@pytest.mark.asyncio
async def test_download_errors_become_failed_results(error, code, retryable) -> None:
    worker, actions = _worker(_FailingStore(error))

    await worker.handle_record(_record())

    failed = _sent(actions)[-1][1]
    assert failed["status"] == "FAILED"
    assert failed["failCode"] == code
    assert failed["retryable"] is retryable
    assert "quality" not in failed
    assert actions[-1][0] == "commit"


@pytest.mark.asyncio
async def test_undecodable_photo_fails_without_retry() -> None:
    worker, actions = _worker(FakePhotoStore(b"not an image"))

    await worker.handle_record(_record())

    failed = _sent(actions)[-1][1]
    assert failed["failCode"] == "INVALID_IMAGE"
    assert failed["retryable"] is False


@pytest.mark.asyncio
async def test_unsupported_content_type_fails_without_downloading() -> None:
    store = FakePhotoStore(_jpeg())
    worker, actions = _worker(store)
    payload = json.loads(_record().value)
    payload["contentType"] = "image/gif"

    await worker.handle_record(_record(payload))

    assert _sent(actions)[-1][1]["failCode"] == "UNSUPPORTED_MEDIA_TYPE"
    assert store.download_count == 0


@pytest.mark.asyncio
async def test_lost_lease_does_not_publish_final_result_or_commit() -> None:
    worker, actions = _worker(FakePhotoStore(_jpeg()), leases=_LeaseLosingStore())

    with pytest.raises(LeaseBusyError):
        await worker.handle_record(_record())

    assert [event["status"] for _, event in _sent(actions)] == ["PROCESSING"]
    assert all(action[0] != "commit" for action in actions)


@pytest.mark.parametrize(
    "mutate",
    [
        lambda p: p.update(schemaVersion=2),
        lambda p: p.update(stage="ANALYSIS"),
        lambda p: p.update(extra=True),
        lambda p: p.pop("objectKey"),
    ],
)
@pytest.mark.asyncio
async def test_invalid_request_goes_to_dlq_and_is_committed(mutate) -> None:
    payload = json.loads(_record().value)
    mutate(payload)
    worker, actions = _worker(FakePhotoStore(_jpeg()))

    await worker.handle_record(_record(payload))

    events = _sent(actions)
    assert [topic for topic, _ in events] == [DLQ_TOPIC]
    assert "objectKey" not in events[0][1]
    assert actions[-1][0] == "commit"


@pytest.mark.asyncio
async def test_key_mismatch_goes_to_dlq() -> None:
    worker, actions = _worker(FakePhotoStore(_jpeg()))

    await worker.handle_record(_record(key=b"pjob-other"))

    assert [topic for topic, _ in _sent(actions)] == [DLQ_TOPIC]


@pytest.mark.asyncio
async def test_slow_quality_check_times_out_as_retryable_failure(monkeypatch) -> None:
    import time

    from app.services import photo_job_service

    def slow(_bytes):
        time.sleep(2)

    monkeypatch.setattr(photo_job_service, "assess_photo_quality", slow)
    service = PhotoJobService(
        store=FakePhotoStore(_jpeg()), timeout_seconds=1, max_concurrency=1
    )
    request = PhotoJobRequest.model_validate_json(_record().value)

    result = await service.process(request)

    assert result.status == "FAILED"
    assert result.failCode == "PHOTO_QUALITY_TIMEOUT"
    assert result.retryable is True


def test_settings_require_gateway_when_enabled(monkeypatch) -> None:
    monkeypatch.setenv("PHOTO_JOB_ENABLED", "true")
    monkeypatch.delenv("MEDIA_GATEWAY_BASE_URL", raising=False)
    monkeypatch.delenv("MEDIA_GATEWAY_INTERNAL_TOKEN", raising=False)

    with pytest.raises(ValueError, match="MEDIA_GATEWAY"):
        PhotoJobSettings.from_env()


def test_settings_default_disabled(monkeypatch) -> None:
    monkeypatch.delenv("PHOTO_JOB_ENABLED", raising=False)

    assert PhotoJobSettings.from_env().enabled is False


@pytest.mark.asyncio
async def test_attempt_interrupted_too_often_is_failed_and_committed() -> None:
    store = FakePhotoStore(_jpeg())
    leases = InMemoryResultLeaseStore()
    worker, actions = _worker(store, leases=leases)
    for _ in range(3):
        await leases.record_delivery("pjob-1:1", 300)

    await worker.handle_record(_record())

    events = _sent(actions)
    assert [event["status"] for _, event in events] == ["FAILED"]
    assert events[0][1]["failCode"] == "PHOTO_WORKER_RETRY_EXHAUSTED"
    assert events[0][1]["retryable"] is True
    assert store.download_count == 0
    assert actions[-1][0] == "commit"


@pytest.mark.asyncio
async def test_timed_out_thread_keeps_its_slot_until_it_finishes(monkeypatch) -> None:
    import asyncio
    import time

    from app.services import photo_job_service

    starts: list[float] = []
    ends: list[float] = []

    def slow(_bytes):
        starts.append(time.monotonic())
        time.sleep(1.5)
        ends.append(time.monotonic())
        raise RuntimeError("never reached in time")

    monkeypatch.setattr(photo_job_service, "assess_photo_quality", slow)
    service = PhotoJobService(
        store=FakePhotoStore(_jpeg()), timeout_seconds=1, max_concurrency=1
    )
    request = PhotoJobRequest.model_validate_json(_record().value)

    first = await service.process(request)
    second = await service.process(request)
    await asyncio.sleep(1.6)

    assert first.failCode == "PHOTO_QUALITY_TIMEOUT"
    assert second.failCode in {"PHOTO_QUALITY_TIMEOUT", "PHOTO_PROCESSING_ERROR"}
    assert len(starts) == 2
    assert starts[1] >= ends[0]
    service.close()


class _IterConsumer(_Consumer):
    def __init__(self, actions: list[tuple], records: list[_Record]) -> None:
        super().__init__(actions)
        self.records = records

    def __aiter__(self):
        return self._iterate()

    async def _iterate(self):
        for record in self.records:
            yield record

    def seek(self, partition, offset) -> None:
        self.actions.append(("seek", partition, offset))


class _BrokenLeaseStore(InMemoryResultLeaseStore):
    async def get_result(self, key):
        raise RuntimeError("redis down")


@pytest.mark.asyncio
async def test_repeated_handling_errors_seek_back_and_mark_worker_unhealthy() -> None:
    import asyncio

    actions: list[tuple] = []
    worker = PhotoJobKafkaWorker(
        consumer=_IterConsumer(actions, [_record() for _ in range(5)]),
        producer=_Producer(actions),
        service=PhotoJobService(store=FakePhotoStore(_jpeg()), timeout_seconds=5, max_concurrency=1),
        leases=_BrokenLeaseStore(),
        topics=PhotoJobTopics(request=REQUEST_TOPIC, result=RESULT_TOPIC, dlq=DLQ_TOPIC),
        lease_seconds=30,
        result_ttl_seconds=300,
        retry_delay_seconds=0,
    )

    await worker._consume()
    worker._task = asyncio.get_running_loop().create_future()

    assert [action[0] for action in actions].count("seek") == 5
    assert all(action[0] != "commit" for action in actions)
    assert worker.is_healthy() is False
    worker._task.cancel()


def test_settings_reject_concurrency_above_one(monkeypatch) -> None:
    monkeypatch.setenv("PHOTO_JOB_MAX_CONCURRENCY", "2")

    with pytest.raises(ValueError, match="PHOTO_JOB_MAX_CONCURRENCY"):
        PhotoJobSettings.from_env()
