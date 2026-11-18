"""Telemetry safety: records hold codes, counts and timestamps only.

Every record is checked before it is stored or exported. A string that looks like
free text, a secret or contact data is rejected instead of being masked, so a bug that
leaks prompt text fails loudly in tests rather than silently writing a redacted copy.
"""

from __future__ import annotations

import hashlib
import re

MAX_STRING = 160

_SECRET_PATTERNS = [
    re.compile(r"sk-[A-Za-z0-9_\-]{12,}"),
    re.compile(r"sk-ant-[A-Za-z0-9_\-]{8,}"),
    re.compile(r"gh[pousr]_[A-Za-z0-9]{20,}"),
    re.compile(r"glpat-[A-Za-z0-9_\-]{12,}"),
    re.compile(r"AKIA[0-9A-Z]{16}"),
    re.compile(r"AIza[0-9A-Za-z_\-]{20,}"),
    re.compile(r"eyJ[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}"),  # JWT
    re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----"),
    re.compile(r"(?i)(password|passwd|secret|api[_-]?key|token)\s*[=:]\s*\S+"),
]
_EMAIL = re.compile(r"[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}")
# Bounded so digit runs inside hex ids (trace_id, span_id, commit) are not mistaken for phones.
_PHONE = re.compile(r"(?<![0-9A-Za-z])01[016789]-?\d{3,4}-?\d{4}(?![0-9A-Za-z])")


class UnsafeTelemetry(ValueError):
    """Raised when a record would carry text that must not be collected."""


def check_string(value: str, path: str) -> None:
    if len(value) > MAX_STRING:
        raise UnsafeTelemetry(f"{path}: string longer than {MAX_STRING} chars")
    if "\n" in value or "\r" in value:
        raise UnsafeTelemetry(f"{path}: multi-line text")
    for pattern in _SECRET_PATTERNS:
        if pattern.search(value):
            raise UnsafeTelemetry(f"{path}: secret-like value")
    if _EMAIL.search(value):
        raise UnsafeTelemetry(f"{path}: e-mail address")
    if _PHONE.search(value):
        raise UnsafeTelemetry(f"{path}: phone number")


def assert_safe(record: object, path: str = "$") -> None:
    """Walk a JSON-like value and reject unsafe strings (keys included)."""
    if record is None or isinstance(record, (bool, int, float)):
        return
    if isinstance(record, str):
        check_string(record, path)
        return
    if isinstance(record, dict):
        for key, value in record.items():
            if not isinstance(key, str):
                raise UnsafeTelemetry(f"{path}: non-string key")
            check_string(key, f"{path}.<key>")
            assert_safe(value, f"{path}.{key}")
        return
    if isinstance(record, (list, tuple)):
        for index, value in enumerate(record):
            assert_safe(value, f"{path}[{index}]")
        return
    raise UnsafeTelemetry(f"{path}: unsupported type {type(record).__name__}")


def fingerprint(text: str) -> dict:
    """Describe free text without keeping it: length and a short hash only."""
    digest = hashlib.sha256(text.encode("utf-8")).hexdigest()[:12]
    return {"sha256_12": digest, "chars": len(text)}


_JIRA_KEY = re.compile(r"(?i)S15P31F104-(\d+)")


def jira_key(branch: str | None) -> str | None:
    """Keep only the Jira key from a branch name (the rest may be free text)."""
    if not branch:
        return None
    match = _JIRA_KEY.search(branch)
    return f"S15P31F104-{match.group(1)}" if match else None
