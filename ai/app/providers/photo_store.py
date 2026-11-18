"""Photo download for the BE-015 photo job worker.

Mirrors the STT media gateway store: ask the internal gateway for a fresh signed
URL, then download with a hard byte limit. Photos are kept in memory because
field photos are capped at 10 MiB by the backend media policy.
"""

from __future__ import annotations

from abc import ABC, abstractmethod
from datetime import datetime, timezone
import httpx

from app.providers.safe_url import is_public_https_url
from app.services.photo_quality import MAX_IMAGE_BYTES


class PhotoStoreError(Exception):
    """Base class for photo download failures."""


class PhotoNotFoundError(PhotoStoreError):
    """The photo object does not exist (not retryable)."""


class PhotoTooLargeError(PhotoStoreError):
    """The photo object exceeds the allowed size (not retryable)."""


class PhotoDownloadError(PhotoStoreError):
    """The photo could not be downloaded due to a transient failure."""


class PhotoStore(ABC):
    @abstractmethod
    def download(self, object_key: str) -> bytes:
        """Return the object bytes or raise a PhotoStoreError."""

    def close(self) -> None:
        """Release resources."""


class MediaGatewayPhotoStore(PhotoStore):
    def __init__(
        self,
        *,
        base_url: str,
        internal_token: str,
        gateway_timeout_seconds: int = 15,
        download_timeout_seconds: int = 60,
        max_bytes: int = MAX_IMAGE_BYTES,
        client: httpx.Client | None = None,
    ) -> None:
        if not base_url:
            raise ValueError(
                "MEDIA_GATEWAY_BASE_URL is required for the media gateway photo store"
            )
        if not internal_token:
            raise ValueError(
                "MEDIA_GATEWAY_INTERNAL_TOKEN is required for the media gateway photo store"
            )
        self._base_url = base_url.rstrip("/")
        self._internal_token = internal_token
        self._gateway_timeout_seconds = gateway_timeout_seconds
        self._download_timeout_seconds = download_timeout_seconds
        self._max_bytes = max_bytes
        self._client = client or httpx.Client(follow_redirects=True)
        self._owns_client = client is None

    def download(self, object_key: str) -> bytes:
        if not object_key:
            raise PhotoNotFoundError("Photo object key is empty")
        download_url = self._issue_download_url(object_key)
        try:
            with self._client.stream(
                "GET",
                download_url,
                timeout=self._download_timeout_seconds,
                # A redirect would skip the URL check below.
                follow_redirects=False,
            ) as response:
                if response.status_code == 404:
                    raise PhotoNotFoundError("Photo object was not found")
                response.raise_for_status()
                declared = response.headers.get("Content-Length")
                if declared is not None:
                    try:
                        if int(declared) > self._max_bytes:
                            raise PhotoTooLargeError(
                                "Photo object exceeds the maximum size"
                            )
                    except ValueError as exc:
                        raise PhotoDownloadError(
                            "Photo object returned an invalid size"
                        ) from exc
                body = bytearray()
                for chunk in response.iter_bytes():
                    body.extend(chunk)
                    if len(body) > self._max_bytes:
                        raise PhotoTooLargeError(
                            "Photo object exceeds the maximum size"
                        )
                return bytes(body)
        except PhotoStoreError:
            raise
        except httpx.HTTPError as exc:
            raise PhotoDownloadError("Photo object download failed") from exc

    def close(self) -> None:
        if self._owns_client:
            self._client.close()

    def _issue_download_url(self, object_key: str) -> str:
        try:
            response = self._client.post(
                f"{self._base_url}/media/download-url",
                headers={
                    "Authorization": f"Bearer {self._internal_token}",
                    "Content-Type": "application/json",
                },
                json={"fileUsage": "FIELD_PHOTO", "s3Key": object_key},
                timeout=self._gateway_timeout_seconds,
            )
            if response.status_code == 404:
                raise PhotoNotFoundError("Photo object was not found")
            response.raise_for_status()
            payload = response.json()
            if not isinstance(payload, dict):
                raise PhotoDownloadError("Media gateway returned an invalid response")
            if (
                payload.get("fileUsage") != "FIELD_PHOTO"
                or payload.get("s3Key") != object_key
            ):
                raise PhotoDownloadError(
                    "Media gateway returned a mismatched photo object"
                )
            expires_at = payload.get("expiresAt")
            if not isinstance(expires_at, str):
                raise PhotoDownloadError("Media gateway returned no URL expiration")
            expiration = datetime.fromisoformat(expires_at.replace("Z", "+00:00"))
            if expiration.tzinfo is None or expiration <= datetime.now(timezone.utc):
                raise PhotoDownloadError(
                    "Media gateway returned an expired download URL"
                )
            download_url = payload.get("downloadUrl")
            if not isinstance(download_url, str) or not download_url:
                raise PhotoDownloadError("Media gateway returned no download URL")
            if not is_public_https_url(download_url):
                raise PhotoDownloadError(
                    "Media gateway returned an unsafe download URL"
                )
            return download_url
        except PhotoStoreError:
            raise
        except (httpx.HTTPError, ValueError, AttributeError) as exc:
            raise PhotoDownloadError(
                "Media gateway download URL request failed"
            ) from exc


class FakePhotoStore(PhotoStore):
    """Deterministic store for unit tests and local Kafka E2E."""

    def __init__(self, payload: bytes = b"") -> None:
        self.payload = payload
        self.download_count = 0

    def download(self, object_key: str) -> bytes:
        self.download_count += 1
        return self.payload
