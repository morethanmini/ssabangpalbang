"""Tests for the photo job media gateway download path."""

import httpx
import pytest

from app.providers.photo_store import (
    MediaGatewayPhotoStore,
    PhotoDownloadError,
    PhotoNotFoundError,
    PhotoTooLargeError,
)

KEY = "field-photo/2026/10/300.jpg"


def _gateway(download: httpx.Response, *, url: str = "https://signed.example/photo"):
    requests: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        requests.append(request)
        if request.url.path == "/media/download-url":
            assert request.headers["Authorization"] == "Bearer test-token"
            assert b'"fileUsage":"FIELD_PHOTO"' in request.read().replace(b" ", b"")
            return httpx.Response(
                200,
                json={
                    "fileUsage": "FIELD_PHOTO",
                    "s3Key": KEY,
                    "downloadUrl": url,
                    "expiresAt": "2099-10-22T03:10:00Z",
                },
            )
        if request.url.path == "/photo":
            return download
        return httpx.Response(500)

    client = httpx.Client(transport=httpx.MockTransport(handler), follow_redirects=True)
    store = MediaGatewayPhotoStore(
        base_url="https://gateway.example",
        internal_token="test-token",
        max_bytes=16,
        client=client,
    )
    return store, requests


def test_download_returns_bytes_from_fresh_signed_url() -> None:
    store, requests = _gateway(httpx.Response(200, content=b"jpeg-bytes"))

    assert store.download(KEY) == b"jpeg-bytes"
    assert [request.url.path for request in requests] == ["/media/download-url", "/photo"]


def test_missing_object_is_not_found() -> None:
    store, _ = _gateway(httpx.Response(404))

    with pytest.raises(PhotoNotFoundError):
        store.download(KEY)


def test_object_over_limit_is_rejected_while_streaming() -> None:
    store, _ = _gateway(httpx.Response(200, content=b"x" * 64))

    with pytest.raises(PhotoTooLargeError):
        store.download(KEY)


def test_transient_error_is_retryable_download_error() -> None:
    store, _ = _gateway(httpx.Response(503))

    with pytest.raises(PhotoDownloadError):
        store.download(KEY)


def test_non_https_signed_url_is_refused() -> None:
    store, requests = _gateway(
        httpx.Response(200, content=b"jpeg-bytes"),
        url="http://signed.example/photo",
    )

    with pytest.raises(PhotoDownloadError):
        store.download(KEY)
    assert [request.url.path for request in requests] == ["/media/download-url"]


@pytest.mark.parametrize(
    "url",
    [
        "https://169.254.169.254/latest/meta-data",
        "https://127.0.0.1/photo",
        "https://10.0.0.5/photo",
        "https://[::1]/photo",
        "https://localhost/photo",
        "https://minio/photo",
        "https://media.internal/photo",
    ],
)
def test_internal_signed_url_is_refused(url: str) -> None:
    store, requests = _gateway(httpx.Response(200, content=b"jpeg-bytes"), url=url)

    with pytest.raises(PhotoDownloadError):
        store.download(KEY)
    assert [request.url.path for request in requests] == ["/media/download-url"]


def test_signed_url_redirect_is_not_followed() -> None:
    store, requests = _gateway(
        httpx.Response(
            302, headers={"Location": "https://169.254.169.254/latest/meta-data"}
        )
    )

    with pytest.raises(PhotoDownloadError):
        store.download(KEY)
    assert [request.url.path for request in requests] == ["/media/download-url", "/photo"]


def test_gateway_requires_configuration() -> None:
    with pytest.raises(ValueError):
        MediaGatewayPhotoStore(base_url="", internal_token="token")
