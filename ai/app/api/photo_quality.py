"""Internal endpoint for the AI-003 photo quality check."""

from __future__ import annotations

import asyncio

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel

from app.services.photo_quality import (
    MAX_IMAGE_BYTES,
    CaptionPolicy,
    PhotoQualityInputError,
    QualityIssue,
    QualityVerdict,
    assess_photo_quality,
)


router = APIRouter(prefix="/internal/v1/photos", tags=["photo-quality"])

_ACCEPTED_CONTENT_TYPES = {"image/jpeg", "image/png", "image/webp"}


class PhotoQualityMetricsResponse(BaseModel):
    width: int
    height: int
    brightnessMean: float
    darkPixelRatio: float
    brightPixelRatio: float
    sharpness: float


class PhotoQualityResponse(BaseModel):
    verdict: QualityVerdict
    issues: list[QualityIssue]
    captionPolicy: CaptionPolicy
    criteriaVersion: str
    metrics: PhotoQualityMetricsResponse
    notes: list[str]


@router.post("/quality", response_model=PhotoQualityResponse)
async def check_photo_quality(request: Request) -> PhotoQualityResponse:
    """Judge one photo sent as the raw request body (image/jpeg|png|webp).

    The verdict is advisory: the app offers "retake or use as is" and the
    photo is still saved for the user's own record either way.
    """
    content_type = (
        request.headers.get("content-type", "").split(";")[0].strip().lower()
    )
    if content_type not in _ACCEPTED_CONTENT_TYPES:
        raise _bad_request(
            415,
            "UNSUPPORTED_MEDIA_TYPE",
            "Content-Type must be image/jpeg, image/png or image/webp",
        )
    declared_length = request.headers.get("content-length")
    if declared_length and declared_length.isdigit():
        if int(declared_length) > MAX_IMAGE_BYTES:
            raise _bad_request(
                413,
                "IMAGE_TOO_LARGE",
                f"image must be at most {MAX_IMAGE_BYTES} bytes",
            )

    body = bytearray()
    async for chunk in request.stream():
        body.extend(chunk)
        if len(body) > MAX_IMAGE_BYTES:
            raise _bad_request(
                413,
                "IMAGE_TOO_LARGE",
                f"image must be at most {MAX_IMAGE_BYTES} bytes",
            )

    try:
        # Decoding and numpy work are CPU-bound; keep the event loop free for
        # the chatbot, health checks and Kafka consumers.
        result = await asyncio.to_thread(assess_photo_quality, bytes(body))
    except PhotoQualityInputError as exc:
        status = 413 if exc.code == "IMAGE_TOO_LARGE" else 422
        raise _bad_request(status, exc.code, str(exc)) from exc

    metrics = result.metrics
    return PhotoQualityResponse(
        verdict=result.verdict,
        issues=list(result.issues),
        captionPolicy=result.caption_policy,
        criteriaVersion=result.criteria_version,
        metrics=PhotoQualityMetricsResponse(
            width=metrics.width,
            height=metrics.height,
            brightnessMean=metrics.brightness_mean,
            darkPixelRatio=metrics.dark_pixel_ratio,
            brightPixelRatio=metrics.bright_pixel_ratio,
            sharpness=metrics.sharpness,
        ),
        notes=list(result.notes),
    )


def _bad_request(status: int, code: str, message: str) -> HTTPException:
    return HTTPException(
        status_code=status,
        detail={"code": code, "message": message},
    )
