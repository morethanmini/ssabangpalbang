"""Answer-time provenance must follow the selected answer, not the last call."""

import asyncio
import json
import hashlib
from pathlib import Path

import httpx
import pytest

from app.prompts.chatbot_prompt import ANSWER_PROMPT_VERSION
from app.prompts import chatbot_prompt
from app.providers.llm_provider import GmsGeminiProvider, LlmJsonResult, OpenAiCompatibleProvider
from app.schemas.chatbot import ChatbotAnswerResponse, ChatbotGeneration, llm_answer_json_schema
from tests.test_chatbot_lazy_web import _service, _request, HIT, WEB
from tests.test_chatbot_transaction import _service as transaction_service, _request as transaction_request


def result(answer, version, sources):
    return LlmJsonResult(
        {"answer": answer, "usedSources": sources, "usedProfile": []},
        provider="gms-gemini", model="configured-alias", version=version,
    )


def patch_client(monkeypatch, handler):
    client = httpx.AsyncClient
    monkeypatch.setattr(httpx, "AsyncClient", lambda **kwargs: client(transport=httpx.MockTransport(handler), **kwargs))


def gemini_response(version):
    return httpx.Response(200, json={
        "modelVersion": version,
        "candidates": [{"finishReason": "STOP", "content": {"parts": [{"text": '{"answer":"ok"}'}]}}],
    })


@pytest.mark.asyncio
@pytest.mark.parametrize("version", ["resolved-model-20261030", None, "", {"untrusted": "object"}])
async def test_gemini_keeps_requested_model_and_response_version_separate(monkeypatch, version):
    patch_client(monkeypatch, lambda request: gemini_response(version))
    provider = GmsGeminiProvider(base_url="https://example.test", api_key="test", model="configured-alias")
    value = await provider.complete_json("system", "user")
    assert value == {"answer": "ok"}
    assert value.model_name == "configured-alias"
    assert value.model_version == (version if isinstance(version, str) and version else None)
    assert "modelVersion" not in value


@pytest.mark.asyncio
async def test_openai_compatible_captures_response_model(monkeypatch):
    patch_client(monkeypatch, lambda request: httpx.Response(200, json={
        "model": "resolved-model-snapshot", "choices": [{"message": {"content": '{"answer":"ok"}'}}],
    }))
    provider = OpenAiCompatibleProvider(base_url="https://example.test", api_key="test", model="configured-alias")
    value = await provider.complete_json("system", "user")
    assert value.model_name == "configured-alias"
    assert value.model_version == "resolved-model-snapshot"


@pytest.mark.asyncio
async def test_concurrent_calls_do_not_share_last_response_metadata(monkeypatch):
    async def handler(request):
        question = json.loads(request.content)["contents"][0]["parts"][0]["text"]
        await asyncio.sleep(0 if question == "second" else 0.01)
        return gemini_response(question)
    patch_client(monkeypatch, handler)
    provider = GmsGeminiProvider(base_url="https://example.test", api_key="test", model="alias")
    first, second = await asyncio.gather(provider.complete_json("system", "first"), provider.complete_json("system", "second"))
    assert (first.model_version, second.model_version) == ("first", "second")


@pytest.mark.asyncio
async def test_final_selected_first_answer_keeps_its_own_version():
    service, *_ = _service(
        (result("first", "version-first", []), result("unused second", "version-second", [])),
        has_reports=True, hits=[HIT], web_results=[WEB],
    )
    response = await service.answer(_request())
    assert response.answer == "first"
    assert response.generation.modelVersion == "version-first"
    assert response.generation.promptVersion == ANSWER_PROMPT_VERSION


@pytest.mark.asyncio
async def test_selected_web_answer_has_second_generation_version():
    service, *_ = _service(
        (result("first", "version-first", []), result("web", "version-second", [2])),
        has_reports=True, hits=[HIT], web_results=[WEB],
    )
    response = await service.answer(_request())
    assert response.answer == "web"
    assert response.generation.modelVersion == "version-second"


@pytest.mark.asyncio
async def test_static_no_evidence_answer_does_not_claim_a_model():
    service, *_ = _service((), has_reports=False, profile=None, web_results=[])
    response = await service.answer(_request())
    assert response.generation == ChatbotGeneration(mode="STATIC")


@pytest.mark.asyncio
async def test_transaction_answer_does_not_claim_llm_usage():
    service, *_ = transaction_service((0, None, None, None, None, None))
    response = await service.answer(transaction_request("최근 6개월 실거래 알려줘"))
    assert response.generation == ChatbotGeneration(mode="TRANSACTION")


def test_legacy_answers_are_unknown_and_llm_schema_cannot_supply_trace():
    response = ChatbotAnswerResponse(answer="old answer")
    assert response.generation is None
    assert "generation" not in llm_answer_json_schema()["properties"]
    with pytest.raises(ValueError):
        ChatbotGeneration(mode="TRANSACTION", modelName="invented model")


def test_prompt_version_is_the_deployed_source_fingerprint():
    assert ANSWER_PROMPT_VERSION == "sha256-" + hashlib.sha256(Path(chatbot_prompt.__file__).read_bytes()).hexdigest()
