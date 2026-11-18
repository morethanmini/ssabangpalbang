"""Shared-secret check for the /internal/v1 routes Spring calls.

The prod ai container has no published port, but network isolation alone lets
any container on the same bridge call the LLM, web search and RAG writes.
Spring and this service already share ``REPORT_INTERNAL_TOKEN`` for the
reverse direction (ai -> backend /internal/v1/reports), so the same secret is
reused instead of adding a new one.
"""

from __future__ import annotations

import hmac
import os

from fastapi import Header, HTTPException


def internal_token() -> str:
    return os.getenv("REPORT_INTERNAL_TOKEN", "").strip()


def require_internal_token(
    authorization: str | None = Header(default=None),
) -> None:
    expected = internal_token()
    # ponytail: an unset token leaves the routes open (local dev without the
    # secret); main.py warns at startup. Fail closed once every env sets it.
    if not expected:
        return
    if authorization is None or not hmac.compare_digest(
        authorization.encode(), f"Bearer {expected}".encode()
    ):
        raise HTTPException(
            status_code=401,
            detail={
                "code": "INTERNAL_UNAUTHORIZED",
                "message": "Missing or invalid internal token",
            },
        )
