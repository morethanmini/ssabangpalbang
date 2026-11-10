"""Media Gateway 계약 테스트. moto로 S3를 흉내 낸다. 값은 모두 지어낸 것이다."""

from __future__ import annotations

from datetime import datetime, timezone

import boto3
import pytest
import requests
from fastapi.testclient import TestClient
from moto import mock_aws

from app.config import Settings
from app.main import Storage, create_app

TOKEN = "t" * 40
BUCKET = "ssbp-media-test"
AUTH = {"Authorization": f"Bearer {TOKEN}"}
JPEG = b"\xff\xd8\xff\xe0" + b"\x00" * 60
PNG = b"\x89PNG\r\n\x1a\n" + b"\x00" * 56


@pytest.fixture()
def env():
    with mock_aws():
        s3 = boto3.client("s3", region_name="ap-northeast-2")
        s3.create_bucket(Bucket=BUCKET, CreateBucketConfiguration={"LocationConstraint": "ap-northeast-2"})
        settings = Settings(
            internal_token=TOKEN,
            bucket=BUCKET,
            region="ap-northeast-2",
            endpoint_url=None,
            public_endpoint_url=None,
            upload_url_ttl_seconds=900,
            download_url_ttl_seconds=300,
        )
        client = TestClient(create_app(settings, Storage(settings, client=s3)))
        yield client, s3


def prepare(client, usage="FIELD_PHOTO", content_type="image/jpeg", size=len(JPEG)):
    response = client.post(
        "/media/upload-url",
        headers=AUTH,
        json={"fileUsage": usage, "contentType": content_type, "sizeBytes": size},
    )
    assert response.status_code == 200, response.text
    return response.json()


def verify(client, key, usage="FIELD_PHOTO", content_type="image/jpeg", size=len(JPEG)):
    return client.post(
        "/media/upload/verify",
        headers=AUTH,
        json={
            "fileUsage": usage,
            "uploadKey": key,
            "s3Key": key,
            "expectedContentType": content_type,
            "expectedSizeBytes": size,
        },
    )


def test_내부_토큰이_없거나_다르면_401(env):
    client, _ = env
    body = {"fileUsage": "FIELD_PHOTO", "contentType": "image/jpeg", "sizeBytes": 10}
    assert client.post("/media/upload-url", json=body).status_code == 401
    assert client.post("/media/upload-url", json=body, headers={"Authorization": "Bearer x"}).status_code == 401


def test_업로드_URL은_임시_경로_PUT과_Content_Type_헤더_하나만_준다(env):
    client, _ = env
    body = prepare(client)

    assert body["fileUsage"] == "FIELD_PHOTO"
    assert body["uploadKey"].startswith("field-photo/pending/")
    assert body["method"] == "PUT"
    assert body["requiredHeaders"] == {"Content-Type": "image/jpeg"}
    assert body["expectedSizeBytes"] == len(JPEG)
    assert datetime.fromisoformat(body["expiresAt"].replace("Z", "+00:00")) > datetime.now(timezone.utc)
    assert body["uploadUrl"].startswith("https://")


@pytest.mark.parametrize(
    ("usage", "content_type", "size", "status", "code"),
    [
        ("UNKNOWN", "image/jpeg", 10, 400, "MEDIA_FILE_USAGE_INVALID"),
        ("FIELD_PHOTO", "application/pdf", 10, 422, "MEDIA_CONTENT_TYPE_INVALID"),
        ("FIELD_PHOTO", "image/jpeg", 10 * 1024 * 1024 + 1, 422, "MEDIA_SIZE_INVALID"),
        ("BM_AD_IMAGE", "image/webp", 10, 422, "MEDIA_CONTENT_TYPE_INVALID"),
    ],
)
def test_용도별_형식과_크기를_지킨다(env, usage, content_type, size, status, code):
    client, _ = env
    response = client.post(
        "/media/upload-url",
        headers=AUTH,
        json={"fileUsage": usage, "contentType": content_type, "sizeBytes": size},
    )
    assert response.status_code == status
    assert response.json()["code"] == code


def test_서명_URL로_올리고_확인하면_다른_최종_경로로_옮기고_임시_파일은_지운다(env):
    client, s3 = env
    body = prepare(client)
    put = requests.put(body["uploadUrl"], data=JPEG, headers=body["requiredHeaders"], timeout=5)
    assert put.status_code == 200

    response = verify(client, body["uploadKey"])

    assert response.status_code == 200, response.text
    result = response.json()
    assert result["verified"] is True
    assert result["s3Key"] != body["uploadKey"]
    assert result["s3Key"].startswith("field-photo/") and "/pending/" not in result["s3Key"]
    assert result["sizeBytes"] == len(JPEG) and result["contentType"] == "image/jpeg"
    assert result["etag"]
    assert s3.list_objects_v2(Bucket=BUCKET, Prefix="field-photo/pending/").get("KeyCount") == 0


def test_확인을_다시_불러도_같은_최종_파일을_돌려준다(env):
    client, s3 = env
    key = prepare(client)["uploadKey"]
    s3.put_object(Bucket=BUCKET, Key=key, Body=JPEG, ContentType="image/jpeg")

    first = verify(client, key).json()
    again = verify(client, key)

    assert again.status_code == 200
    assert again.json() == first


@pytest.mark.parametrize(
    ("content_type", "size", "code"),
    [
        ("image/jpeg", len(JPEG) + 1, "MEDIA_SIZE_MISMATCH"),
        ("image/png", len(JPEG), "MEDIA_CONTENT_TYPE_INVALID"),
    ],
)
def test_크기나_형식이_다르면_422이고_최종_파일을_만들지_않는다(env, content_type, size, code):
    client, s3 = env
    key = prepare(client)["uploadKey"]
    s3.put_object(Bucket=BUCKET, Key=key, Body=JPEG, ContentType="image/jpeg")

    response = verify(client, key, content_type=content_type, size=size)

    assert response.status_code == 422
    assert response.json()["code"] == code
    assert s3.list_objects_v2(Bucket=BUCKET, Prefix="field-photo/").get("KeyCount") == 1


def test_형식을_위장한_파일은_거부한다(env):
    client, s3 = env
    key = prepare(client, size=len(PNG))["uploadKey"]
    s3.put_object(Bucket=BUCKET, Key=key, Body=PNG, ContentType="image/jpeg")

    response = verify(client, key, size=len(PNG))

    assert response.status_code == 422
    assert response.json()["code"] == "MEDIA_CONTENT_TYPE_INVALID"


def test_올리지_않은_파일은_404_다른_용도_경로는_400(env):
    client, _ = env
    key = prepare(client)["uploadKey"]
    assert verify(client, key).status_code == 404
    assert verify(client, key, usage="CHAT_IMAGE").status_code == 400
    assert verify(client, "field-photo/abc").status_code == 400


def test_다운로드_URL은_최종_파일만_주고_없으면_404(env):
    client, s3 = env
    key = prepare(client)["uploadKey"]
    s3.put_object(Bucket=BUCKET, Key=key, Body=JPEG, ContentType="image/jpeg")
    final_key = verify(client, key).json()["s3Key"]

    ok = client.post("/media/download-url", headers=AUTH, json={"fileUsage": "FIELD_PHOTO", "s3Key": final_key})
    assert ok.status_code == 200
    assert ok.json()["s3Key"] == final_key
    assert requests.get(ok.json()["downloadUrl"], timeout=5).content == JPEG

    pending = client.post("/media/download-url", headers=AUTH, json={"fileUsage": "FIELD_PHOTO", "s3Key": key})
    assert pending.status_code == 400
    missing = client.post(
        "/media/download-url", headers=AUTH, json={"fileUsage": "FIELD_PHOTO", "s3Key": "field-photo/none"}
    )
    assert missing.status_code == 404


def test_삭제는_지정한_파일만_지우고_다시_불러도_성공한다(env):
    client, s3 = env
    s3.put_object(Bucket=BUCKET, Key="field-photo/a", Body=JPEG, ContentType="image/jpeg")
    s3.put_object(Bucket=BUCKET, Key="field-photo/b", Body=JPEG, ContentType="image/jpeg")
    body = {"fileUsage": "FIELD_PHOTO", "s3Key": "field-photo/a"}

    assert client.post("/media/delete", headers=AUTH, json=body).json() == {
        "deleted": True,
        "fileUsage": "FIELD_PHOTO",
        "s3Key": "field-photo/a",
    }
    assert client.post("/media/delete", headers=AUTH, json=body).status_code == 200
    assert s3.list_objects_v2(Bucket=BUCKET, Prefix="field-photo/")["KeyCount"] == 1
    other = client.post("/media/delete", headers=AUTH, json={"fileUsage": "FIELD_PHOTO", "s3Key": "chat-image/x"})
    assert other.status_code == 400


def test_BM_사진은_bm_images_아래에_둔다(env):
    client, s3 = env
    body = prepare(client, usage="BM_AD_IMAGE", content_type="image/png", size=len(PNG))
    assert body["uploadKey"].startswith("bm-images/pending/")
    s3.put_object(Bucket=BUCKET, Key=body["uploadKey"], Body=PNG, ContentType="image/png")

    result = verify(client, body["uploadKey"], usage="BM_AD_IMAGE", content_type="image/png", size=len(PNG)).json()

    assert result["s3Key"].startswith("bm-images/") and result["s3Key"] != body["uploadKey"]


WAV = b"RIFF\x00\x00\x00\x00WAVEfmt " + b"\x00" * 48


def test_팔방이_음성은_tts_audio_아래에_두고_형식과_크기를_지킨다(env):
    client, s3 = env
    body = prepare(client, usage="TTS_AUDIO", content_type="audio/wav", size=len(WAV))
    assert body["uploadKey"].startswith("tts-audio/pending/")
    s3.put_object(Bucket=BUCKET, Key=body["uploadKey"], Body=WAV, ContentType="audio/wav")

    result = verify(client, body["uploadKey"], usage="TTS_AUDIO", content_type="audio/wav", size=len(WAV)).json()

    assert result["s3Key"].startswith("tts-audio/") and result["s3Key"] != body["uploadKey"]
    for content_type, size in (("audio/webm", 10), ("audio/wav", 10 * 1024 * 1024 + 1)):
        response = client.post(
            "/media/upload-url",
            headers=AUTH,
            json={"fileUsage": "TTS_AUDIO", "contentType": content_type, "sizeBytes": size},
        )
        assert response.status_code == 422
