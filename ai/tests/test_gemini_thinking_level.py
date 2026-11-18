"""Gemini thinking level (generationConfig.thinkingConfig), used by AI-005 photo suggestion."""

from __future__ import annotations

import json

import httpx
import pytest

from app.prompts.photo_item_suggestion import RESPONSE_SCHEMA as SUGGESTION_SCHEMA
from app.providers.llm_provider import (
    GmsGeminiProvider,
    LlmProviderError,
    OpenAiCompatibleProvider,
    create_llm_provider,
)

BASE_URL = "https://gms.example/gmsapi/generativelanguage.googleapis.com"


class _FakeTransport(httpx.AsyncBaseTransport):
    def __init__(self) -> None:
        self.requests: list[httpx.Request] = []

    async def handle_async_request(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        text = '{"suggestions":[]}'
        return httpx.Response(
            200,
            json={"candidates": [{"content": {"parts": [{"text": text}]}, "finishReason": "STOP"}]},
        )


def _patch_async_client(monkeypatch, transport: _FakeTransport) -> None:
    real_async_client = httpx.AsyncClient

    class _Client:
        def __init__(self, *args, **kwargs):
            self._client = real_async_client(transport=transport)

        async def __aenter__(self):
            await self._client.__aenter__()
            return self._client

        async def __aexit__(self, *args):
            return await self._client.__aexit__(*args)

    monkeypatch.setattr(httpx, "AsyncClient", _Client)


def _gemini(**kwargs) -> GmsGeminiProvider:
    return GmsGeminiProvider(
        base_url=BASE_URL,
        api_key="test-key",
        model="gemini-3.5-flash",
        response_schema=SUGGESTION_SCHEMA,
        **kwargs,
    )


async def _sent_generation_config(monkeypatch, provider: GmsGeminiProvider) -> dict:
    transport = _FakeTransport()
    _patch_async_client(monkeypatch, transport)
    await provider.complete_json("system", "user")
    assert len(transport.requests) == 1
    return json.loads(transport.requests[0].content)["generationConfig"]


@pytest.mark.asyncio
async def test_thinking_level_is_sent_next_to_the_response_schema(monkeypatch):
    config = await _sent_generation_config(monkeypatch, _gemini(thinking_level="low"))

    assert config["thinkingConfig"] == {"thinkingLevel": "low"}
    assert config["responseSchema"] == SUGGESTION_SCHEMA
    assert config["temperature"] == 0.2


@pytest.mark.asyncio
async def test_no_thinking_level_keeps_the_request_unchanged(monkeypatch):
    config = await _sent_generation_config(monkeypatch, _gemini())

    assert "thinkingConfig" not in config


def test_unknown_thinking_level_is_rejected():
    with pytest.raises(LlmProviderError, match="thinking level"):
        _gemini(thinking_level="turbo")


def _photo_env(monkeypatch) -> None:
    monkeypatch.setenv("AI_PROVIDER", "gms-gemini")
    monkeypatch.setenv("AI_API_BASE_URL", BASE_URL)
    monkeypatch.setenv("AI_API_KEY", "key")
    monkeypatch.setenv("AI_MODEL", "gemini-3.5-flash")
    for name in (
        "AI_THINKING_LEVEL",
        "PHOTO_SUGGESTION_AI_THINKING_LEVEL",
        "CHATBOT_AI_THINKING_LEVEL",
        "PHOTO_SUGGESTION_AI_PROVIDER",
        "CHATBOT_AI_PROVIDER",
    ):
        monkeypatch.delenv(name, raising=False)


def test_caller_default_is_used_when_no_env_is_set(monkeypatch):
    _photo_env(monkeypatch)

    provider = create_llm_provider(purpose="PHOTO_SUGGESTION", thinking_level="low")

    assert provider.thinking_level == "low"


def test_purpose_env_overrides_the_caller_default(monkeypatch):
    _photo_env(monkeypatch)
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_THINKING_LEVEL", "HIGH")

    provider = create_llm_provider(purpose="PHOTO_SUGGESTION", thinking_level="low")

    assert provider.thinking_level == "high"


def test_env_default_turns_the_thinking_level_off(monkeypatch):
    """Rollback without a release: PHOTO_SUGGESTION_AI_THINKING_LEVEL=default."""
    _photo_env(monkeypatch)
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_THINKING_LEVEL", "default")

    provider = create_llm_provider(purpose="PHOTO_SUGGESTION", thinking_level="low")

    assert provider.thinking_level is None


def test_photo_setting_does_not_reach_other_purposes(monkeypatch):
    _photo_env(monkeypatch)
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_THINKING_LEVEL", "low")

    for purpose in (None, "CHATBOT"):
        assert create_llm_provider(purpose=purpose).thinking_level is None


def test_bad_env_value_fails_when_the_provider_is_built(monkeypatch):
    _photo_env(monkeypatch)
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_THINKING_LEVEL", "turbo")

    with pytest.raises(LlmProviderError, match="thinking level"):
        create_llm_provider(purpose="PHOTO_SUGGESTION", thinking_level="low")


def test_openai_compatible_provider_ignores_the_thinking_level(monkeypatch):
    _photo_env(monkeypatch)
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_PROVIDER", "openai-compatible")

    provider = create_llm_provider(purpose="PHOTO_SUGGESTION", thinking_level="low")

    assert isinstance(provider, OpenAiCompatibleProvider)
    assert not hasattr(provider, "thinking_level")
