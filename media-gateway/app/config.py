"""환경변수 설정. 비밀값(토큰·AWS 키)은 로그에 남기지 않는다."""

from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    internal_token: str
    bucket: str
    region: str
    endpoint_url: str | None
    public_endpoint_url: str | None
    upload_url_ttl_seconds: int
    download_url_ttl_seconds: int
    create_bucket: bool = False

    @staticmethod
    def from_env() -> "Settings":
        token = os.environ.get("MEDIA_GATEWAY_INTERNAL_TOKEN", "")
        if len(token) < 32:
            raise RuntimeError("MEDIA_GATEWAY_INTERNAL_TOKEN must be at least 32 characters")
        bucket = os.environ.get("MEDIA_S3_BUCKET", "").strip()
        if not bucket:
            raise RuntimeError("MEDIA_S3_BUCKET is required")
        upload_ttl = int(os.environ.get("MEDIA_UPLOAD_URL_TTL_SECONDS", "900"))
        download_ttl = int(os.environ.get("MEDIA_DOWNLOAD_URL_TTL_SECONDS", "300"))
        # 계약: 업로드 URL은 임시 파일 보관 기한(24시간)을 넘지 않는다.
        if not 60 <= upload_ttl <= 24 * 3600 or not 30 <= download_ttl <= 3600:
            raise RuntimeError("media URL TTL settings are out of range")
        return Settings(
            internal_token=token,
            bucket=bucket,
            region=os.environ.get("AWS_REGION", "ap-northeast-2"),
            # 로컬 MinIO 등 S3 호환 저장소일 때만 쓴다. AWS S3면 비워 둔다.
            endpoint_url=os.environ.get("MEDIA_S3_ENDPOINT_URL") or None,
            # 서명 URL을 앱·브라우저가 접근할 주소로 만들 때(MinIO). AWS S3면 비워 둔다.
            public_endpoint_url=os.environ.get("MEDIA_S3_PUBLIC_ENDPOINT_URL") or None,
            upload_url_ttl_seconds=upload_ttl,
            download_url_ttl_seconds=download_ttl,
            # 로컬 MinIO 전용: 버킷이 없으면 만든다. 운영 S3는 버킷을 미리 만들고 이 값을 켜지 않는다.
            create_bucket=os.environ.get("MEDIA_S3_CREATE_BUCKET", "false").lower() == "true",
        )
