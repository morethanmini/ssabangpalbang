"""파일 용도별 저장 규칙. 백엔드 MediaFilePolicy·BM 사진 계약과 같은 값이다."""

from __future__ import annotations

from dataclasses import dataclass

MB = 1024 * 1024

IMAGE_TYPES = frozenset({"image/jpeg", "image/png", "image/webp"})
AUDIO_TYPES = frozenset(
    {
        "audio/m4a",
        "audio/mp4",
        "audio/mpeg",
        "audio/wav",
        "audio/x-wav",
        "audio/webm",
        "audio/aac",
        "audio/x-m4a",
    }
)


@dataclass(frozen=True)
class UsagePolicy:
    prefix: str
    content_types: frozenset[str]
    max_bytes: int


POLICIES: dict[str, UsagePolicy] = {
    "FIELD_PHOTO": UsagePolicy("field-photo/", IMAGE_TYPES, 10 * MB),
    "CHAT_IMAGE": UsagePolicy("chat-image/", IMAGE_TYPES, 10 * MB),
    "POST_ATTACHMENT": UsagePolicy(
        "post-attachment/", IMAGE_TYPES | {"application/pdf"}, 20 * MB
    ),
    "STT_AUDIO": UsagePolicy("stt-audio/", AUDIO_TYPES, 50 * MB),
    # AI-019 팔방이 음성(GPU가 만든 안내 음성). 녹음(stt-audio/) 만료·삭제 규칙과 섞이지 않게 따로 둔다.
    "TTS_AUDIO": UsagePolicy("tts-audio/", frozenset({"audio/wav", "audio/mpeg"}), 10 * MB),
    # contracts/bm-ad-image-storage-v1.md: 관리자 BM 사진은 bm-images/ 아래, PNG/JPEG 10MiB 이하.
    "BM_AD_IMAGE": UsagePolicy(
        "bm-images/", frozenset({"image/jpeg", "image/png"}), 10 * MB
    ),
}

PENDING_SEGMENT = "pending/"
MAX_KEY_LENGTH = 500


def is_valid_key(usage: str, key: str, *, allow_pending: bool) -> bool:
    """용도 접두사 아래의 관리 경로인지. 다른 용도·경로 조작·제어 문자는 거부한다."""
    policy = POLICIES[usage]
    if not key or len(key) > MAX_KEY_LENGTH or ".." in key or "//" in key:
        return False
    if any(ord(ch) < 32 or ord(ch) == 127 for ch in key):
        return False
    if not key.startswith(policy.prefix):
        return False
    rest = key[len(policy.prefix):]
    if rest.startswith(PENDING_SEGMENT):
        return allow_pending and len(rest) > len(PENDING_SEGMENT)
    return len(rest) > 0


def final_key_for(usage: str, upload_key: str) -> str:
    """업로드 키에서 최종 키를 정한다. 같은 업로드는 항상 같은 최종 키라 확인을 다시 불러도 결과가 같다."""
    policy = POLICIES[usage]
    return policy.prefix + upload_key[len(policy.prefix) + len(PENDING_SEGMENT):]


def is_pending_key(usage: str, key: str) -> bool:
    return key.startswith(POLICIES[usage].prefix + PENDING_SEGMENT)


def matches_signature(content_type: str, head: bytes) -> bool:
    """올린 파일의 앞부분이 선언한 형식과 맞는지(형식 위장 방지). 디코딩까지 하지는 않는다."""
    ct = content_type.lower()
    if ct == "image/jpeg":
        return head.startswith(b"\xff\xd8\xff")
    if ct == "image/png":
        return head.startswith(b"\x89PNG\r\n\x1a\n")
    if ct == "image/webp":
        return head[:4] == b"RIFF" and head[8:12] == b"WEBP"
    if ct == "application/pdf":
        return head.startswith(b"%PDF-")
    if ct in {"audio/wav", "audio/x-wav"}:
        return head[:4] == b"RIFF" and head[8:12] == b"WAVE"
    if ct == "audio/webm":
        return head.startswith(b"\x1a\x45\xdf\xa3")
    if ct in {"audio/m4a", "audio/x-m4a", "audio/mp4"}:
        return head[4:8] == b"ftyp"
    if ct == "audio/mpeg":
        return head.startswith(b"ID3") or (len(head) > 1 and head[0] == 0xFF and head[1] & 0xE0 == 0xE0)
    if ct == "audio/aac":
        return len(head) > 1 and head[0] == 0xFF and head[1] & 0xF0 == 0xF0
    return False
