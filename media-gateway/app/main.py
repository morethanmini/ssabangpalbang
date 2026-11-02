"""싸방팔방 Media Gateway (INF-008 / S15P31F104-239).

백엔드·AI 서버가 내부 토큰으로 부르는 4개 경로만 제공한다. 앱은 여기서 받은 서명 URL로 S3에 직접 올리고 받는다.

- POST /media/upload-url     임시 경로(pending/)에 올릴 서명 PUT URL
- POST /media/upload/verify  올린 파일 크기·형식·앞부분 확인 후 최종 경로로 복사(멱등)
- POST /media/download-url   최종 파일의 짧은 서명 GET URL
- POST /media/delete         지정한 파일만 삭제(없어도 성공)

계약: backend MediaGatewayClient, contracts/bm-ad-image-storage-v1.md.
"""

from __future__ import annotations

import hmac
import logging
import uuid
from datetime import datetime, timedelta, timezone
from typing import Any

import boto3
from botocore.client import BaseClient
from botocore.config import Config
from botocore.exceptions import ClientError
from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field

from app.config import Settings
from app.policy import (
    POLICIES,
    final_key_for,
    is_pending_key,
    is_valid_key,
    matches_signature,
)

log = logging.getLogger("media-gateway")


class GatewayError(Exception):
    def __init__(self, status: int, code: str, message: str, details: dict[str, Any] | None = None):
        self.status = status
        self.code = code
        self.message = message
        self.details = details or {}


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class UploadUrlRequest(_Body):
    fileUsage: str
    contentType: str = Field(min_length=1, max_length=100)
    sizeBytes: int = Field(ge=1)


class VerifyRequest(_Body):
    fileUsage: str
    uploadKey: str = Field(min_length=1, max_length=500)
    s3Key: str | None = Field(default=None, max_length=500)
    expectedContentType: str = Field(min_length=1, max_length=100)
    expectedSizeBytes: int = Field(ge=1)


class ObjectRequest(_Body):
    fileUsage: str
    s3Key: str = Field(min_length=1, max_length=500)


def _iso(value: datetime) -> str:
    return value.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")


class Storage:
    """S3 호출을 모은다. 서명 URL은 앱이 접근할 주소(public endpoint)로 만든다."""

    def __init__(self, settings: Settings, client: BaseClient | None = None, presign_client: BaseClient | None = None):
        self.settings = settings
        config = Config(signature_version="s3v4", s3={"addressing_style": "virtual" if not settings.endpoint_url else "path"})
        self.client = client or boto3.client(
            "s3", region_name=settings.region, endpoint_url=settings.endpoint_url, config=config
        )
        self.presign_client = presign_client or (
            boto3.client(
                "s3",
                region_name=settings.region,
                endpoint_url=settings.public_endpoint_url,
                config=config,
            )
            if settings.public_endpoint_url
            else self.client
        )

    def ensure_bucket(self) -> None:
        try:
            self.client.head_bucket(Bucket=self.settings.bucket)
        except ClientError:
            self.client.create_bucket(Bucket=self.settings.bucket)

    def head(self, key: str) -> dict[str, Any] | None:
        try:
            return self.client.head_object(Bucket=self.settings.bucket, Key=key)
        except ClientError as error:
            if error.response.get("Error", {}).get("Code") in {"404", "NoSuchKey", "NotFound"}:
                return None
            raise

    def first_bytes(self, key: str, length: int = 16) -> bytes:
        response = self.client.get_object(Bucket=self.settings.bucket, Key=key, Range=f"bytes=0-{length - 1}")
        return response["Body"].read()

    def copy_if_match(self, source: str, target: str, etag: str) -> None:
        self.client.copy_object(
            Bucket=self.settings.bucket,
            Key=target,
            CopySource={"Bucket": self.settings.bucket, "Key": source},
            CopySourceIfMatch=etag,
            MetadataDirective="COPY",
        )

    def delete(self, key: str) -> None:
        self.client.delete_object(Bucket=self.settings.bucket, Key=key)

    def presign_put(self, key: str, content_type: str, size: int) -> str:
        # Content-Length도 서명에 넣어 선언한 크기와 다른 파일은 S3가 거부한다.
        return self.presign_client.generate_presigned_url(
            "put_object",
            Params={"Bucket": self.settings.bucket, "Key": key, "ContentType": content_type, "ContentLength": size},
            ExpiresIn=self.settings.upload_url_ttl_seconds,
        )

    def presign_get(self, key: str) -> str:
        return self.presign_client.generate_presigned_url(
            "get_object",
            Params={"Bucket": self.settings.bucket, "Key": key},
            ExpiresIn=self.settings.download_url_ttl_seconds,
        )


def create_app(settings: Settings | None = None, storage: Storage | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    storage = storage or Storage(settings)
    app = FastAPI(title="ssabangpalbang-media-gateway", docs_url=None, redoc_url=None, openapi_url=None)
    if settings.create_bucket:
        storage.ensure_bucket()

    @app.exception_handler(GatewayError)
    async def gateway_error(_: Request, error: GatewayError) -> JSONResponse:
        return JSONResponse(
            status_code=error.status,
            content={"code": error.code, "message": error.message, "details": error.details},
        )

    @app.exception_handler(ClientError)
    async def storage_error(_: Request, error: ClientError) -> JSONResponse:
        log.warning("S3 call failed: %s", error.response.get("Error", {}).get("Code"))
        return JSONResponse(status_code=503, content={"code": "MEDIA_STORAGE_UNAVAILABLE", "message": "storage unavailable"})

    def authorize(authorization: str | None = Header(default=None)) -> None:
        expected = "Bearer " + settings.internal_token
        if authorization is None or not hmac.compare_digest(authorization.encode(), expected.encode()):
            raise HTTPException(status_code=401, detail="unauthorized")

    def policy_of(usage: str):
        policy = POLICIES.get(usage)
        if policy is None:
            # 모르는 용도를 다른 용도로 바꿔 처리하지 않는다.
            raise GatewayError(400, "MEDIA_FILE_USAGE_INVALID", "unknown fileUsage")
        return policy

    @app.get("/health")
    def health() -> dict[str, str]:
        return {"status": "UP"}

    @app.post("/media/upload-url", dependencies=[Depends(authorize)])
    def upload_url(body: UploadUrlRequest) -> dict[str, Any]:
        policy = policy_of(body.fileUsage)
        content_type = body.contentType.lower()
        if content_type not in policy.content_types:
            raise GatewayError(422, "MEDIA_CONTENT_TYPE_INVALID", "content type not allowed")
        if body.sizeBytes > policy.max_bytes:
            raise GatewayError(422, "MEDIA_SIZE_INVALID", "file too large", {"maxBytes": policy.max_bytes})
        key = f"{policy.prefix}pending/{uuid.uuid4()}"
        expires_at = datetime.now(timezone.utc) + timedelta(seconds=settings.upload_url_ttl_seconds)
        return {
            "fileUsage": body.fileUsage,
            "uploadKey": key,
            "uploadUrl": storage.presign_put(key, content_type, body.sizeBytes),
            "method": "PUT",
            "requiredHeaders": {"Content-Type": content_type},
            "expectedSizeBytes": body.sizeBytes,
            "expiresAt": _iso(expires_at),
        }

    @app.post("/media/upload/verify", dependencies=[Depends(authorize)])
    def verify(body: VerifyRequest) -> dict[str, Any]:
        policy_of(body.fileUsage)
        upload_key = body.uploadKey
        if body.s3Key is not None and body.s3Key != upload_key:
            raise GatewayError(400, "MEDIA_KEY_INVALID", "uploadKey and s3Key differ")
        if not is_valid_key(body.fileUsage, upload_key, allow_pending=True) or not is_pending_key(
            body.fileUsage, upload_key
        ):
            raise GatewayError(400, "MEDIA_KEY_INVALID", "not an upload key")
        expected_type = body.expectedContentType.lower()
        final_key = final_key_for(body.fileUsage, upload_key)

        # 멱등: 이미 최종 파일이 있으면(응답 유실 뒤 재호출, 임시 파일 정리 뒤 포함) 같은 결과를 돌려준다.
        final = storage.head(final_key)
        if final is not None:
            _require_matches(final, expected_type, body.expectedSizeBytes)
            return _verified(body.fileUsage, final_key, final)

        pending = storage.head(upload_key)
        if pending is None:
            raise GatewayError(404, "MEDIA_OBJECT_NOT_FOUND", "uploaded object not found")
        _require_matches(pending, expected_type, body.expectedSizeBytes)
        if not matches_signature(expected_type, storage.first_bytes(upload_key)):
            raise GatewayError(
                422,
                "MEDIA_CONTENT_TYPE_INVALID",
                "file content does not match content type",
                {"expectedContentType": expected_type},
            )
        try:
            storage.copy_if_match(upload_key, final_key, pending["ETag"])
        except ClientError as error:
            if error.response.get("Error", {}).get("Code") in {"PreconditionFailed", "412"}:
                raise GatewayError(409, "MEDIA_UPLOAD_CHANGED", "uploaded object changed during verification")
            raise
        storage.delete(upload_key)
        final = storage.head(final_key)
        if final is None:
            raise GatewayError(503, "MEDIA_STORAGE_UNAVAILABLE", "final object missing after copy")
        return _verified(body.fileUsage, final_key, final)

    @app.post("/media/download-url", dependencies=[Depends(authorize)])
    def download_url(body: ObjectRequest) -> dict[str, Any]:
        policy_of(body.fileUsage)
        if not is_valid_key(body.fileUsage, body.s3Key, allow_pending=False):
            raise GatewayError(400, "MEDIA_KEY_INVALID", "not a managed object key")
        if storage.head(body.s3Key) is None:
            raise GatewayError(404, "MEDIA_OBJECT_NOT_FOUND", "object not found")
        expires_at = datetime.now(timezone.utc) + timedelta(seconds=settings.download_url_ttl_seconds)
        return {
            "fileUsage": body.fileUsage,
            "s3Key": body.s3Key,
            "downloadUrl": storage.presign_get(body.s3Key),
            "expiresAt": _iso(expires_at),
        }

    @app.post("/media/delete", dependencies=[Depends(authorize)])
    def delete(body: ObjectRequest) -> dict[str, Any]:
        policy_of(body.fileUsage)
        if not is_valid_key(body.fileUsage, body.s3Key, allow_pending=True):
            raise GatewayError(400, "MEDIA_KEY_INVALID", "not a managed object key")
        # 지정한 파일만 지운다. 없는 파일도 이미 없는 것으로 보고 성공한다.
        storage.delete(body.s3Key)
        return {"deleted": True, "fileUsage": body.fileUsage, "s3Key": body.s3Key}

    return app


def _require_matches(head: dict[str, Any], expected_type: str, expected_size: int) -> None:
    actual_size = int(head.get("ContentLength", -1))
    if actual_size != expected_size:
        raise GatewayError(
            422,
            "MEDIA_SIZE_MISMATCH",
            "size mismatch",
            {"expectedSizeBytes": expected_size, "actualSizeBytes": actual_size},
        )
    actual_type = (head.get("ContentType") or "").split(";")[0].strip().lower()
    if actual_type != expected_type:
        raise GatewayError(
            422,
            "MEDIA_CONTENT_TYPE_INVALID",
            "content type mismatch",
            {"expectedContentType": expected_type, "actualContentType": actual_type},
        )


def _verified(usage: str, key: str, head: dict[str, Any]) -> dict[str, Any]:
    return {
        "verified": True,
        "fileUsage": usage,
        "s3Key": key,
        "contentType": (head.get("ContentType") or "").split(";")[0].strip().lower(),
        "sizeBytes": int(head["ContentLength"]),
        "etag": str(head.get("ETag", "")).strip('"'),
    }
