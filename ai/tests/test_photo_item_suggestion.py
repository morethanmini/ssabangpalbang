"""AI-005 photo item suggestion: model output checks and the schemaVersion 2 job flow."""

from __future__ import annotations

import asyncio
import json
from dataclasses import dataclass

import pytest

from app.messaging.kafka_photo_job import PhotoJobKafkaWorker, PhotoJobTopics
from app.messaging.result_lease_store import InMemoryResultLeaseStore
from app.prompts.photo_item_suggestion import PROMPT_VERSION, build_user_prompt
from app.providers.llm_provider import FakeLlmProvider, LlmJsonResult, LlmProviderError
from app.providers.photo_store import PhotoStore
from app.schemas.photo_job import (
    PHOTO_JOB_FINAL_RESULT_ADAPTER,
    ItemSuggestionJobRequest,
)
from app.services.photo_item_suggestion import (
    PhotoItemSuggestionError,
    PhotoItemSuggestionService,
)
from app.services.photo_job_service import PhotoJobService

REQUEST_TOPIC = "field-visit.photo-job.request.v1"
RESULT_TOPIC = "field-visit.photo-job.result.v1"
DLQ_TOPIC = "field-visit.photo-job.request.dlq.v1"


def _request_payload(**overrides) -> dict:
    payload = {
        "schemaVersion": 2,
        "jobId": "pjob-7",
        "attemptNo": 1,
        "stage": "ITEM_SUGGESTION",
        "draftId": 31,
        "photoVersion": "file-901",
        "observations": [
            {"observationId": "obs-1", "text": "주차장 입구 바닥에 물이 고여 있음"},
            {"observationId": "obs-2", "text": "벽면에 얼룩 같은 자국이 보임"},
        ],
        "candidates": [
            {"checklistItemId": 501, "category": "주차·차량", "question": "비 온 뒤 배수 상태"},
            {"checklistItemId": 502, "category": "외관", "question": "외벽 균열·누수 흔적"},
            {"checklistItemId": 503, "category": "생활", "question": "놀이터 위치"},
        ],
    }
    payload.update(overrides)
    return payload


def _request(**overrides) -> ItemSuggestionJobRequest:
    return ItemSuggestionJobRequest.model_validate(_request_payload(**overrides))


def _item(observation_id="obs-1", item_id=501, text="바닥에 물이 고여 있음", **extra) -> dict:
    item = {
        "observationId": observation_id,
        "checklistItemId": item_id,
        "observationText": text,
        "reason": "고인 물은 배수 상태를 보여 주는 근거입니다.",
        "uncertainty": "LOW",
    }
    item.update(extra)
    return item


# --- service ---------------------------------------------------------------


@pytest.mark.asyncio
async def test_valid_answer_becomes_suggestions_with_trace_meta() -> None:
    raw = LlmJsonResult(
        {"suggestions": [_item(), _item("obs-2", 502, "얼룩 같은 자국", uncertainty="HIGH")]},
        provider="gms-gemini",
        model="gemini-3.5-flash",
        version=None,
    )
    provider = FakeLlmProvider(raw)

    payload = await PhotoItemSuggestionService(provider).suggest(_request())

    assert payload.state == "SUCCEEDED"
    assert [(s.observationId, s.checklistItemId, s.uncertainty) for s in payload.suggestions] == [
        ("obs-1", 501, "LOW"),
        ("obs-2", 502, "HIGH"),
    ]
    assert payload.meta.model == "gemini-3.5-flash"
    assert payload.meta.promptVersion == PROMPT_VERSION


@pytest.mark.asyncio
async def test_links_outside_the_request_and_repeats_are_dropped() -> None:
    provider = FakeLlmProvider(
        {
            "suggestions": [
                _item(item_id=999),  # not a candidate
                _item(observation_id="obs-9"),  # not an observation
                _item(text="  물 고임  "),  # kept, trimmed
                _item("obs-2", 501, "얼룩"),  # same item again: first one wins
                _item("obs-2", 502, "   "),  # blank text
            ]
        }
    )

    payload = await PhotoItemSuggestionService(provider).suggest(_request())

    assert [(s.observationId, s.checklistItemId, s.observationText) for s in payload.suggestions] == [
        ("obs-1", 501, "물 고임")
    ]
    assert payload.meta.model is None


@pytest.mark.asyncio
async def test_no_match_is_an_empty_success() -> None:
    payload = await PhotoItemSuggestionService(FakeLlmProvider({"suggestions": []})).suggest(
        _request()
    )

    assert payload.state == "SUCCEEDED"
    assert payload.suggestions == []


@pytest.mark.asyncio
async def test_no_candidates_skips_the_model() -> None:
    provider = FakeLlmProvider(error=AssertionError("model must not be called"))

    payload = await PhotoItemSuggestionService(provider).suggest(_request(candidates=[]))

    assert payload.suggestions == []
    assert provider.last_user is None


@pytest.mark.asyncio
async def test_long_text_is_cut_to_contract_limits() -> None:
    provider = FakeLlmProvider(
        {"suggestions": [_item(text="가" * 2500, reason="나" * 700)]}
    )

    payload = await PhotoItemSuggestionService(provider).suggest(_request())

    assert len(payload.suggestions[0].observationText) == 2000
    assert len(payload.suggestions[0].reason) == 500


@pytest.mark.asyncio
async def test_provider_failure_is_retryable() -> None:
    provider = FakeLlmProvider(error=LlmProviderError("upstream 503", status_code=503))

    with pytest.raises(PhotoItemSuggestionError) as caught:
        await PhotoItemSuggestionService(provider).suggest(_request())

    assert caught.value.code == "PHOTO_SUGGESTION_PROVIDER_FAILED"
    assert caught.value.retryable is True


@pytest.mark.parametrize(
    "raw",
    [
        {"items": []},
        {"suggestions": [_item(uncertainty="SURE")]},
        {"suggestions": [_item(score=0.9)]},
        {"suggestions": [_item(item_id="501")]},
    ],
)
@pytest.mark.asyncio
async def test_malformed_answer_fails_instead_of_guessing(raw) -> None:
    with pytest.raises(PhotoItemSuggestionError) as caught:
        await PhotoItemSuggestionService(FakeLlmProvider(raw)).suggest(_request())

    assert caught.value.code == "PHOTO_SUGGESTION_INVALID_RESPONSE"


def test_user_prompt_carries_only_observations_and_candidates() -> None:
    prompt = json.loads(build_user_prompt(_request()))

    assert prompt["observations"][0] == {
        "observationId": "obs-1",
        "text": "주차장 입구 바닥에 물이 고여 있음",
    }
    assert prompt["candidates"][1] == {
        "checklistItemId": 502,
        "category": "외관",
        "question": "외벽 균열·누수 흔적",
    }
    assert set(prompt) == {"observations", "candidates"}


# --- Kafka job flow ----------------------------------------------------------


@dataclass
class _Record:
    topic: str
    partition: int
    offset: int
    key: bytes | None
    value: bytes


class _Actions:
    def __init__(self) -> None:
        self.items: list[tuple] = []

    async def send_and_wait(self, topic: str, *, key: bytes, value: bytes) -> None:
        self.items.append(("send", topic, key, value))

    async def commit(self, offsets) -> None:
        self.items.append(("commit", offsets))


class _NoPhotoStore(PhotoStore):
    def download(self, object_key: str) -> bytes:
        raise AssertionError("draft analysis must not download photos")


class _SlowProvider(FakeLlmProvider):
    async def complete_json(self, system_prompt: str, user_prompt: str) -> dict:
        await asyncio.sleep(5)
        return {"suggestions": []}


def _record(payload: dict, *, key: bytes = b"pjob-7") -> _Record:
    return _Record(REQUEST_TOPIC, 0, 7, key, json.dumps(payload).encode("utf-8"))


def _worker(provider=None, *, timeout_seconds: int = 5):
    actions = _Actions()
    service = PhotoJobService(
        store=_NoPhotoStore(),
        timeout_seconds=timeout_seconds,
        max_concurrency=1,
        suggestion=PhotoItemSuggestionService(provider) if provider else None,
    )
    worker = PhotoJobKafkaWorker(
        consumer=actions,
        producer=actions,
        service=service,
        leases=InMemoryResultLeaseStore(),
        topics=PhotoJobTopics(request=REQUEST_TOPIC, result=RESULT_TOPIC, dlq=DLQ_TOPIC),
        lease_seconds=30,
        result_ttl_seconds=300,
    )
    return worker, actions


def _sent(actions: _Actions) -> list[tuple[str, dict]]:
    return [
        (item[1], json.loads(item[3].decode("utf-8")))
        for item in actions.items
        if item[0] == "send"
    ]


@pytest.mark.asyncio
async def test_item_suggestion_job_publishes_v2_processing_then_completed() -> None:
    worker, actions = _worker(FakeLlmProvider({"suggestions": [_item()]}))

    await worker.handle_record(_record(_request_payload()))

    events = _sent(actions)
    assert [topic for topic, _ in events] == [RESULT_TOPIC, RESULT_TOPIC]
    processing, completed = events[0][1], events[1][1]
    assert processing["schemaVersion"] == 2
    assert processing["stage"] == "ITEM_SUGGESTION"
    assert processing["status"] == "PROCESSING"
    assert completed["schemaVersion"] == 2
    assert completed["status"] == "COMPLETED"
    assert "quality" not in completed
    assert completed["suggestion"] == {
        "state": "SUCCEEDED",
        "suggestions": [_item()],
        "meta": {"promptVersion": PROMPT_VERSION},
    }
    assert actions.items[-1][0] == "commit"
    # The cached copy (Redis in production) must read back as the same result.
    PHOTO_JOB_FINAL_RESULT_ADAPTER.validate_json(json.dumps(completed))


@pytest.mark.asyncio
async def test_redelivered_suggestion_job_republishes_without_calling_the_model() -> None:
    provider = FakeLlmProvider({"suggestions": [_item()]})
    worker, actions = _worker(provider)
    await worker.handle_record(_record(_request_payload()))
    provider.error = AssertionError("model must not be called again")

    await worker.handle_record(_record(_request_payload()))

    statuses = [event["status"] for _, event in _sent(actions)]
    assert statuses == ["PROCESSING", "COMPLETED", "COMPLETED"]


@pytest.mark.asyncio
async def test_model_failure_is_a_v2_failed_result() -> None:
    worker, actions = _worker(FakeLlmProvider(error=LlmProviderError("boom")))

    await worker.handle_record(_record(_request_payload()))

    failed = _sent(actions)[-1][1]
    assert failed["schemaVersion"] == 2
    assert failed["status"] == "FAILED"
    assert failed["failCode"] == "PHOTO_SUGGESTION_PROVIDER_FAILED"
    assert failed["retryable"] is True
    assert actions.items[-1][0] == "commit"


@pytest.mark.asyncio
async def test_slow_model_times_out_as_retryable_failure() -> None:
    worker, actions = _worker(_SlowProvider(), timeout_seconds=1)

    await worker.handle_record(_record(_request_payload()))

    failed = _sent(actions)[-1][1]
    assert failed["failCode"] == "PHOTO_SUGGESTION_TIMEOUT"
    assert failed["retryable"] is True


@pytest.mark.asyncio
async def test_suggestion_without_a_configured_model_fails_clearly() -> None:
    worker, actions = _worker(provider=None)

    await worker.handle_record(_record(_request_payload()))

    failed = _sent(actions)[-1][1]
    assert failed["failCode"] == "PHOTO_SUGGESTION_UNAVAILABLE"
    assert failed["retryable"] is False


@pytest.mark.asyncio
async def test_observation_job_is_answered_as_unavailable_not_dead_lettered() -> None:
    worker, actions = _worker(FakeLlmProvider({"suggestions": []}))
    payload = {
        "schemaVersion": 2,
        "jobId": "pjob-7",
        "attemptNo": 1,
        "stage": "OBSERVATION",
        "photoFileId": 901,
        "objectKey": "field-photo/31/901.jpg",
        "contentType": "image/jpeg",
        "draftId": 31,
        "photoVersion": "file-901",
    }

    await worker.handle_record(_record(payload))

    events = _sent(actions)
    assert [topic for topic, _ in events] == [RESULT_TOPIC, RESULT_TOPIC]
    failed = events[-1][1]
    assert failed["schemaVersion"] == 2
    assert failed["stage"] == "OBSERVATION"
    assert failed["failCode"] == "PHOTO_OBSERVATION_UNAVAILABLE"


@pytest.mark.parametrize(
    "mutate",
    [
        lambda p: p.update(schemaVersion=1),
        lambda p: p.update(objectKey="field-photo/31/901.jpg"),
        lambda p: p.update(observations=[]),
        lambda p: p.update(
            observations=[
                {"observationId": "obs-1", "text": "a"},
                {"observationId": "obs-1", "text": "b"},
            ]
        ),
        lambda p: p["candidates"].append(dict(p["candidates"][0])),
        lambda p: p["observations"][0].update(text="   "),
    ],
)
@pytest.mark.asyncio
async def test_invalid_suggestion_request_goes_to_dlq(mutate) -> None:
    payload = _request_payload()
    mutate(payload)
    worker, actions = _worker(FakeLlmProvider({"suggestions": []}))

    await worker.handle_record(_record(payload))

    assert [topic for topic, _ in _sent(actions)] == [DLQ_TOPIC]
    assert actions.items[-1][0] == "commit"
