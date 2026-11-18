"""Logs must not carry signed download URLs or chatbot search text (BE-016 T7)."""

import logging
from pathlib import Path

import httpx
import pytest

from app.main import configure_logging
from app.providers.audio_store import MediaGatewayAudioStore
from app.providers.photo_store import MediaGatewayPhotoStore
from app.providers.web_search_provider import KakaoWebSearchProvider
from app.rag.search import ApartmentProfile
from app.rag.settings_chatbot import ChatbotSettings, WebSearchSettings
from app.schemas.chatbot import ChatbotAnswerRequest
from app.services.chatbot_answer_service import ChatbotAnswerService


_PINNED = ("httpx", "httpcore")
SIGNATURE = "X-Amz-Signature"
AUDIO_URL = (
    "https://bucket.s3.example/stt/test.m4a"
    "?X-Amz-Credential=AKIDEXAMPLE&X-Amz-Signature=deadbeefcafe"
)
PHOTO_URL = (
    "https://bucket.s3.example/photo"
    "?X-Amz-Credential=AKIDEXAMPLE&X-Amz-Signature=feedfacecafe"
)


@pytest.fixture
def debug_logging(monkeypatch, caplog):
    """Run with LOG_LEVEL=DEBUG and restore logger levels afterwards."""
    monkeypatch.setenv("LOG_LEVEL", "DEBUG")
    root = logging.getLogger()
    saved = {name: logging.getLogger(name).level for name in _PINNED}
    saved_root = root.level
    for name in _PINNED:
        logging.getLogger(name).setLevel(logging.NOTSET)
    caplog.set_level(logging.DEBUG)
    try:
        yield caplog
    finally:
        for name, level in saved.items():
            logging.getLogger(name).setLevel(level)
        root.setLevel(saved_root)


def _audio_store() -> MediaGatewayAudioStore:
    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path == "/media/download-url":
            return httpx.Response(
                200,
                json={
                    "fileUsage": "STT_AUDIO",
                    "s3Key": "stt/test.m4a",
                    "downloadUrl": AUDIO_URL,
                    "expiresAt": "2099-07-30T03:10:00Z",
                },
            )
        return httpx.Response(200, content=b"audio-bytes")

    client = httpx.Client(
        transport=httpx.MockTransport(handler), follow_redirects=True
    )
    return MediaGatewayAudioStore(
        base_url="https://gateway.example",
        internal_token="test-token",
        client=client,
    )


def test_httpx_logger_is_warning_or_higher(debug_logging) -> None:
    configure_logging()

    for name in _PINNED:
        logger = logging.getLogger(name)
        assert logger.getEffectiveLevel() >= logging.WARNING
        assert not logger.isEnabledFor(logging.INFO)
        assert not logger.isEnabledFor(logging.DEBUG)


def test_audio_download_does_not_log_signed_url(
    debug_logging, tmp_path: Path
) -> None:
    # Control: without the pin httpx really does log the signed URL at INFO,
    # so the assertion below is not vacuous.
    _audio_store().download("stt/test.m4a", tmp_path / "control.audio")
    assert SIGNATURE in debug_logging.text
    debug_logging.clear()

    configure_logging()
    destination = tmp_path / "source.audio"
    _audio_store().download("stt/test.m4a", destination)

    assert destination.read_bytes() == b"audio-bytes"
    assert SIGNATURE not in debug_logging.text
    assert "bucket.s3.example" not in debug_logging.text
    assert "test-token" not in debug_logging.text


def test_photo_download_does_not_log_signed_url(debug_logging) -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path == "/media/download-url":
            return httpx.Response(
                200,
                json={
                    "fileUsage": "FIELD_PHOTO",
                    "s3Key": "field-photo/1.jpg",
                    "downloadUrl": PHOTO_URL,
                    "expiresAt": "2099-10-22T03:10:00Z",
                },
            )
        return httpx.Response(200, content=b"jpeg-bytes")

    configure_logging()
    store = MediaGatewayPhotoStore(
        base_url="https://gateway.example",
        internal_token="test-token",
        client=httpx.Client(
            transport=httpx.MockTransport(handler), follow_redirects=True
        ),
    )

    assert store.download("field-photo/1.jpg") == b"jpeg-bytes"
    assert SIGNATURE not in debug_logging.text
    assert "bucket.s3.example" not in debug_logging.text


class _RecordingProvider:
    def __init__(self, payload):
        self.payload = payload

    async def complete_json(self, system_prompt, user_prompt):
        return self.payload


async def test_chatbot_web_query_is_not_logged(debug_logging) -> None:
    rewritten = "강남구 도곡동 재개발 추진 현황"
    question = "도곡렉슬 근처 재개발 어떻게 되고 있어"
    kakao_requests: list[httpx.Request] = []

    def kakao(request: httpx.Request) -> httpx.Response:
        kakao_requests.append(request)
        return httpx.Response(200, json={"documents": []})

    configure_logging()
    service = ChatbotAnswerService(
        provider=_RecordingProvider({"answer": "답변", "usedSources": []}),
        rewrite_provider=_RecordingProvider({"query": rewritten}),
        embedder=object(),
        connection_factory=lambda: None,
        settings=ChatbotSettings(
            search_rewrite_enabled=True,
            lazy_web_enabled=False,
        ),
        web_settings=WebSearchSettings(),
    )
    service.web_search_provider = KakaoWebSearchProvider(
        WebSearchSettings(provider="kakao", api_key="test-kakao-key"),
        client_factory=lambda **kwargs: httpx.AsyncClient(
            transport=httpx.MockTransport(kakao), **kwargs
        ),
    )
    service._fetch_profile = lambda request: (
        ApartmentProfile(
            "도곡렉슬", "서울 강남구", "강남구", "도곡동", 3002, "2006-01", 4000
        ),
        False,
    )
    service._retrieve = lambda request: []

    response = await service.answer(
        ChatbotAnswerRequest(
            apartmentId=221, apartmentName="도곡렉슬", question=question
        )
    )

    assert response.basisType == "NONE"
    assert kakao_requests, "Kakao search must actually be called"
    assert f"Chatbot web search query length={len(rewritten)}" in (
        debug_logging.text
    )
    assert rewritten not in debug_logging.text
    assert question not in debug_logging.text
    assert "query=" not in debug_logging.text
    assert "test-kakao-key" not in debug_logging.text
