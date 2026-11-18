"""AI-005 photo suggestion provider settings, as the production compose passes them.

Production leaves the shared AI_MODEL / AI_API_BASE_URL empty and gives the
photo suggestion worker its own PHOTO_SUGGESTION_AI_* values (key = GMS_KEY).
"""

from __future__ import annotations

from types import SimpleNamespace

import app.messaging.photo_job_runtime as runtime_module
from app.providers.llm_provider import GmsGeminiProvider, create_llm_provider

GMS_BASE_URL = "https://gms.example/gmsapi/generativelanguage.googleapis.com"


def _production_env(monkeypatch):
    # Shared AI_* stays empty in production; only the provider name is set.
    monkeypatch.setenv("AI_PROVIDER", "gms-gemini")
    monkeypatch.setenv("AI_API_BASE_URL", "")
    monkeypatch.setenv("AI_MODEL", "")
    monkeypatch.setenv("AI_API_KEY", "shared-key")
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_PROVIDER", "gms-gemini")
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_API_BASE_URL", GMS_BASE_URL)
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_API_KEY", "photo-key")
    monkeypatch.setenv("PHOTO_SUGGESTION_AI_MODEL", "gemini-3.5-flash")
    for name in ("CHATBOT_AI_PROVIDER", "CHATBOT_AI_API_BASE_URL", "CHATBOT_AI_MODEL"):
        monkeypatch.delenv(name, raising=False)


def test_photo_suggestion_provider_uses_scoped_settings(monkeypatch):
    _production_env(monkeypatch)

    provider = create_llm_provider(purpose="PHOTO_SUGGESTION")

    assert isinstance(provider, GmsGeminiProvider)
    assert provider.is_configured()
    assert provider.model == "gemini-3.5-flash"
    assert provider.api_key == "photo-key"
    assert provider._endpoint() == (
        f"{GMS_BASE_URL}/v1beta/models/gemini-3.5-flash:generateContent"
    )


def test_photo_suggestion_settings_do_not_leak_to_other_purposes(monkeypatch):
    _production_env(monkeypatch)

    shared = create_llm_provider(purpose=None)
    chatbot = create_llm_provider(purpose="CHATBOT")

    for provider in (shared, chatbot):
        assert provider.model == ""
        assert provider.base_url == ""
        assert provider.api_key == "shared-key"


def test_photo_job_runtime_builds_suggestion_from_scoped_settings(monkeypatch):
    _production_env(monkeypatch)
    monkeypatch.setattr(runtime_module, "RedisResultLeaseStore", lambda **_: object())
    monkeypatch.setattr(
        runtime_module, "create_photo_job_kafka_clients", lambda _: (object(), object())
    )
    monkeypatch.setattr(runtime_module, "PhotoJobKafkaWorker", lambda **_: object())
    settings = SimpleNamespace(
        media_gateway_base_url="https://media.example",
        media_gateway_internal_token="token",
        media_gateway_timeout_seconds=3,
        media_download_timeout_seconds=10,
        timeout_seconds=60,
        max_concurrency=1,
        redis_host="redis",
        redis_port=6379,
        redis_password="",
        redis_key_prefix="photo",
        request_topic="req",
        result_topic="res",
        dlq_topic="dlq",
        redis_lease_seconds=60,
        redis_result_ttl_seconds=60,
        max_deliveries=3,
        retry_delay_seconds=1,
    )

    runtime = runtime_module.create_photo_job_runtime(settings)
    try:
        provider = runtime._service._suggestion._provider
        assert provider.is_configured()
        assert provider.model == "gemini-3.5-flash"
        assert provider.api_key == "photo-key"
        # Both stages think low (measured 2026-11-06, see PHOTO_SUGGESTION_THINKING_LEVEL).
        catalog_provider = runtime._service._suggestion._catalog_provider
        assert provider.thinking_level == "low"
        assert catalog_provider.thinking_level == "low"
    finally:
        runtime._service.close()
