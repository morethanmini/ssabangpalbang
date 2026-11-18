"""Internal endpoint for AI-008 voice → checklist distribution suggestions."""

from __future__ import annotations

import asyncio
import os

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, ConfigDict, Field

from app.config import load_ai_env
from app.rag.embedder import get_shared_embedder_for
from app.services.voice_distribution import (
    DistributionItem,
    DistributionStatus,
    DistributionThresholds,
    TranscriptPiece,
    distribute,
)

router = APIRouter(prefix="/internal/v1/stt", tags=["voice-distribution"])


class _Model(BaseModel):
    model_config = ConfigDict(extra="forbid")


class DistributionSegmentRequest(_Model):
    seq: int = Field(ge=0)
    startMs: int | None = Field(default=None, ge=0)
    endMs: int | None = Field(default=None, ge=0)
    text: str = Field(min_length=1, max_length=20_000)


class DistributionItemRequest(_Model):
    checklistItemId: int = Field(ge=1)
    text: str = Field(min_length=1, max_length=1_000)


class DistributionRequest(_Model):
    segments: list[DistributionSegmentRequest] = Field(max_length=5_000)
    items: list[DistributionItemRequest] = Field(max_length=500)


class DistributionCandidateResponse(BaseModel):
    checklistItemId: int
    score: float


class DistributionSpanResponse(BaseModel):
    seq: int
    charStart: int
    charEnd: int
    text: str
    startMs: int | None
    endMs: int | None
    timeEstimated: bool
    status: DistributionStatus
    candidates: list[DistributionCandidateResponse]


class DistributionResponse(BaseModel):
    spans: list[DistributionSpanResponse]
    model: str
    minScore: float


def _thresholds() -> DistributionThresholds:
    return DistributionThresholds(
        min_score=float(os.getenv("VOICE_DISTRIBUTION_MIN_SCORE", "0.60")),
        min_margin=float(os.getenv("VOICE_DISTRIBUTION_MIN_MARGIN", "0.02")),
        max_candidates=int(os.getenv("VOICE_DISTRIBUTION_MAX_CANDIDATES", "3")),
    )


def _model_name() -> str:
    return os.getenv("RAG_EMBEDDING_MODEL", "dragonkue/multilingual-e5-small-ko-v2").strip()


@router.post("/distribution", response_model=DistributionResponse)
async def suggest_distribution(request: DistributionRequest) -> DistributionResponse:
    """Suggest the caller's own checklist items for each transcript sentence.

    The caller (backend) sends only the requesting member's items, so a span can
    never be suggested for someone else's checklist.
    """
    load_ai_env()
    try:
        thresholds = _thresholds()
    except ValueError as exc:
        raise HTTPException(
            status_code=503,
            detail={"code": "DISTRIBUTION_MISCONFIGURED", "message": str(exc)},
        ) from exc
    model_name = _model_name()
    pieces = [
        TranscriptPiece(seq=s.seq, text=s.text, start_ms=s.startMs, end_ms=s.endMs)
        for s in request.segments
    ]
    items = [
        DistributionItem(checklist_item_id=i.checklistItemId, text=i.text)
        for i in request.items
    ]
    device = os.getenv("RAG_EMBEDDING_DEVICE", "cpu").strip()
    loaded: list[str] = []

    def encoder_factory():
        encoder = get_shared_embedder_for(model_name, device)
        loaded.append(getattr(encoder, "model_name", model_name))
        return encoder

    try:
        # Model loading and encoding are CPU-bound; both run off the event loop, and
        # the model is not loaded at all when there is nothing to classify.
        spans = await asyncio.to_thread(
            distribute, pieces, items, encoder_factory, thresholds
        )
    except Exception as exc:
        raise HTTPException(
            status_code=503,
            detail={
                "code": "DISTRIBUTION_UNAVAILABLE",
                "message": "voice distribution model is unavailable",
            },
        ) from exc
    return DistributionResponse(
        spans=[
            DistributionSpanResponse(
                seq=span.seq,
                charStart=span.char_start,
                charEnd=span.char_end,
                text=span.text,
                startMs=span.start_ms,
                endMs=span.end_ms,
                timeEstimated=span.time_estimated,
                status=span.status,
                candidates=[
                    DistributionCandidateResponse(
                        checklistItemId=c.checklist_item_id, score=c.score
                    )
                    for c in span.candidates
                ],
            )
            for span in spans
        ],
        model=loaded[0] if loaded else model_name,
        minScore=thresholds.min_score,
    )
