"""Strict Kafka contracts for the BE-015 photo job queue.

Request:  field-visit.photo-job.request.v1 (key = jobId), produced by Spring Boot.
Result:   field-visit.photo-job.result.v1  (key = jobId), produced by this worker.

schemaVersion 1 is the AI-003 quality stage on a field record. schemaVersion 2 is
the BE-076 photo draft analysis: OBSERVATION (AI-004) and ITEM_SUGGESTION
(AI-005). See docs/contracts/be-076-photo-draft-apply-DRAFT.md section 4.
schemaVersion 3 is ITEM_SUGGESTION with the full-catalog stage (section 4-2).
"""

from __future__ import annotations

from datetime import datetime, timezone
from typing import Annotated, Literal

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    TypeAdapter,
    field_validator,
    model_validator,
)


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


def _require_timezone(value: datetime) -> datetime:
    if value.tzinfo is None or value.utcoffset() is None:
        raise ValueError("timestamp must include a timezone")
    return value


class _ContractModel(BaseModel):
    model_config = ConfigDict(extra="forbid")


PhotoJobStage = Literal["QUALITY_CHECK", "OBSERVATION", "ITEM_SUGGESTION"]
DRAFT_ANALYSIS_SCHEMA_VERSION = 2
# ITEM_SUGGESTION with the full-catalog stage (contract section 4-2).
CATALOG_SCHEMA_VERSION = 3
IssueCode = Annotated[str, Field(pattern=r"^[A-Z][A-Z_]{0,39}$")]


class PhotoJobRequest(_ContractModel):
    schemaVersion: Literal[1]
    jobId: str = Field(min_length=1, max_length=50)
    attemptNo: int = Field(ge=1)
    stage: Literal["QUALITY_CHECK"]
    photoFileId: int = Field(ge=1)
    objectKey: str = Field(min_length=1, max_length=500)
    contentType: str = Field(min_length=1, max_length=100)

    @field_validator("jobId", "objectKey", "contentType")
    @classmethod
    def reject_blank(cls, value: str) -> str:
        return _reject_blank(value)


def _reject_blank(value: str) -> str:
    if not value.strip():
        raise ValueError("must not be blank")
    return value


class ObservationJobRequest(_ContractModel):
    """AI-004 request. Parsed so the worker can answer it instead of dead-lettering it."""

    schemaVersion: Literal[2]
    jobId: str = Field(min_length=1, max_length=50)
    attemptNo: int = Field(ge=1)
    stage: Literal["OBSERVATION"]
    photoFileId: int = Field(ge=1)
    objectKey: str = Field(min_length=1, max_length=500)
    contentType: str = Field(min_length=1, max_length=100)
    draftId: int = Field(ge=1)
    photoVersion: str = Field(min_length=1, max_length=200)


class SuggestionObservation(_ContractModel):
    observationId: str = Field(min_length=1, max_length=50)
    text: str = Field(min_length=1, max_length=1000)

    _not_blank = field_validator("observationId", "text")(_reject_blank)


class SuggestionCandidate(_ContractModel):
    checklistItemId: int = Field(ge=1)
    category: str | None = Field(default=None, max_length=100)
    question: str = Field(min_length=1, max_length=500)


# Contract section 4-2: itemCode is at most 64 characters (no fixed format).
ItemCode = Annotated[str, Field(min_length=1, max_length=64)]
MAX_CATALOG_CANDIDATES = 300


class CatalogSuggestionCandidate(_ContractModel):
    """A full-catalog item that is not in the member's checklist yet (no checklistItemId)."""

    itemCode: ItemCode
    category: str | None = Field(default=None, max_length=100)
    question: str = Field(min_length=1, max_length=500)

    _not_blank = field_validator("itemCode", "question")(_reject_blank)


class ItemSuggestionJobRequest(_ContractModel):
    """
    AI-005 request. Observations come from AI-004; candidates are fixed by the server.

    schemaVersion 2: candidates (the member's own checklist) only, one stage.
    schemaVersion 3 (contract section 4-2): also catalogCandidates, full-catalog items the
    member can add, already without the titles the member has. They are tried only for
    observations no checklist item took, and every result suggestion carries inChecklist.
    """

    schemaVersion: Literal[2, 3]
    jobId: str = Field(min_length=1, max_length=50)
    attemptNo: int = Field(ge=1)
    stage: Literal["ITEM_SUGGESTION"]
    draftId: int = Field(ge=1)
    photoVersion: str = Field(min_length=1, max_length=200)
    observations: list[SuggestionObservation] = Field(min_length=1, max_length=20)
    candidates: list[SuggestionCandidate] = Field(max_length=200)
    catalogCandidates: list[CatalogSuggestionCandidate] = Field(
        default_factory=list, max_length=MAX_CATALOG_CANDIDATES
    )

    @model_validator(mode="after")
    def ids_are_unique(self) -> "ItemSuggestionJobRequest":
        observation_ids = [item.observationId for item in self.observations]
        candidate_ids = [item.checklistItemId for item in self.candidates]
        item_codes = [item.itemCode for item in self.catalogCandidates]
        if len(set(observation_ids)) != len(observation_ids):
            raise ValueError("observationId must be unique")
        if len(set(candidate_ids)) != len(candidate_ids):
            raise ValueError("checklistItemId must be unique")
        if len(set(item_codes)) != len(item_codes):
            raise ValueError("itemCode must be unique")
        if self.schemaVersion == 2 and "catalogCandidates" in self.model_fields_set:
            raise ValueError("catalogCandidates needs schemaVersion 3")
        return self

    @property
    def catalog_mode(self) -> bool:
        """schemaVersion 3: run the catalog stage and mark every suggestion with inChecklist."""
        return self.schemaVersion == CATALOG_SCHEMA_VERSION


AnyPhotoJobRequest = Annotated[
    PhotoJobRequest | ObservationJobRequest | ItemSuggestionJobRequest,
    Field(discriminator="stage"),
]
PHOTO_JOB_REQUEST_ADAPTER: TypeAdapter[AnyPhotoJobRequest] = TypeAdapter(
    AnyPhotoJobRequest
)


class _PhotoJobResult(_ContractModel):
    schemaVersion: Literal[1, 2, 3] = 1
    jobId: str = Field(min_length=1, max_length=50)
    attemptNo: int = Field(ge=1)
    stage: PhotoJobStage = "QUALITY_CHECK"

    @model_validator(mode="after")
    def version_matches_stage(self) -> "_PhotoJobResult":
        if self.stage == "QUALITY_CHECK":
            allowed = {1}
        elif self.stage == "ITEM_SUGGESTION":
            allowed = {DRAFT_ANALYSIS_SCHEMA_VERSION, CATALOG_SCHEMA_VERSION}
        else:
            allowed = {DRAFT_ANALYSIS_SCHEMA_VERSION}
        if self.schemaVersion not in allowed:
            raise ValueError("schemaVersion does not match stage")
        return self


class PhotoJobProcessingResult(_PhotoJobResult):
    status: Literal["PROCESSING"] = "PROCESSING"
    startedAt: datetime

    @field_validator("startedAt")
    @classmethod
    def timestamp_has_timezone(cls, value: datetime) -> datetime:
        return _require_timezone(value)


class PhotoQualityPayload(_ContractModel):
    verdict: Literal["OK", "RETAKE_RECOMMENDED"]
    issues: list[IssueCode] = Field(max_length=8)
    captionPolicy: Literal["NORMAL", "UNCERTAIN_ONLY"]
    criteriaVersion: str = Field(min_length=1, max_length=50)

    @model_validator(mode="after")
    def verdict_matches_issues(self) -> "PhotoQualityPayload":
        if (self.verdict == "OK") != (not self.issues):
            raise ValueError("verdict OK must have no issues and vice versa")
        return self


Uncertainty = Literal["LOW", "MEDIUM", "HIGH"]


class AnalysisMeta(_ContractModel):
    """Tracing only. Kept apart from the server's suggestionVersion."""

    model: str | None = Field(default=None, max_length=100)
    promptVersion: str | None = Field(default=None, max_length=100)


class SuggestionItem(_ContractModel):
    """
    One link from an observation to an item.

    schemaVersion 2: checklistItemId only, and itemCode/inChecklist stay None so they
    are left out of the message (the v2 server rejects unknown fields). schemaVersion 3:
    inChecklist is always set; True carries checklistItemId, False carries itemCode.
    None fields are left out rather than sent as null.
    """

    observationId: str = Field(min_length=1, max_length=50)
    checklistItemId: int | None = Field(default=None, ge=1)
    itemCode: ItemCode | None = None
    inChecklist: bool | None = None
    observationText: str = Field(min_length=1, max_length=2000)
    reason: str = Field(min_length=1, max_length=500)
    uncertainty: Uncertainty

    @model_validator(mode="after")
    def target_matches_in_checklist(self) -> "SuggestionItem":
        if (self.checklistItemId is None) == (self.itemCode is None):
            raise ValueError("exactly one of checklistItemId and itemCode is required")
        in_checklist = self.checklistItemId is not None
        if self.inChecklist is None and not in_checklist:
            raise ValueError("a catalog suggestion must set inChecklist=false")
        if self.inChecklist is not None and self.inChecklist != in_checklist:
            raise ValueError("inChecklist does not match checklistItemId/itemCode")
        return self


class SuggestionPayload(_ContractModel):
    # FALLBACK is allowed by the contract; this worker never produces it today.
    state: Literal["SUCCEEDED", "FALLBACK"]
    suggestions: list[SuggestionItem] = Field(max_length=50)
    meta: AnalysisMeta


class PhotoJobCompletedResult(_PhotoJobResult):
    status: Literal["COMPLETED"] = "COMPLETED"
    completedAt: datetime
    quality: PhotoQualityPayload | None = None
    suggestion: SuggestionPayload | None = None

    @field_validator("completedAt")
    @classmethod
    def timestamp_has_timezone(cls, value: datetime) -> datetime:
        return _require_timezone(value)

    @model_validator(mode="after")
    def payload_matches_stage(self) -> "PhotoJobCompletedResult":
        has_quality = self.quality is not None
        has_suggestion = self.suggestion is not None
        if self.stage == "QUALITY_CHECK" and not (has_quality and not has_suggestion):
            raise ValueError("QUALITY_CHECK result needs quality only")
        if self.stage == "ITEM_SUGGESTION" and not (has_suggestion and not has_quality):
            raise ValueError("ITEM_SUGGESTION result needs suggestion only")
        if self.stage == "OBSERVATION":
            raise ValueError("OBSERVATION results are not produced by this worker")
        if self.suggestion is not None:
            marked = [item.inChecklist is not None for item in self.suggestion.suggestions]
            if self.schemaVersion == CATALOG_SCHEMA_VERSION and not all(marked):
                raise ValueError("schemaVersion 3 suggestions must all set inChecklist")
            # The v2 server rejects unknown fields: no inChecklist/itemCode at all.
            if self.schemaVersion == DRAFT_ANALYSIS_SCHEMA_VERSION and any(marked):
                raise ValueError("schemaVersion 2 suggestions cannot carry inChecklist")
        return self


class PhotoJobFailedResult(_PhotoJobResult):
    status: Literal["FAILED"] = "FAILED"
    failCode: str = Field(min_length=1, max_length=100)
    failReason: str = Field(min_length=1, max_length=500)
    retryable: bool
    failedAt: datetime

    @field_validator("failedAt")
    @classmethod
    def timestamp_has_timezone(cls, value: datetime) -> datetime:
        return _require_timezone(value)


PhotoJobFinalResult = Annotated[
    PhotoJobCompletedResult | PhotoJobFailedResult,
    Field(discriminator="status"),
]
PHOTO_JOB_FINAL_RESULT_ADAPTER: TypeAdapter[PhotoJobFinalResult] = TypeAdapter(
    PhotoJobFinalResult
)


class PhotoJobRequestDlq(_ContractModel):
    schemaVersion: Literal[1] = 1
    sourceTopic: str
    sourcePartition: int
    sourceOffset: int
    key: str = Field(max_length=100)
    failReason: str
    failedAt: datetime
