"""Strict Kafka contracts for the BE-015 photo job queue (AI-003 quality stage).

Request:  field-visit.photo-job.request.v1 (key = jobId), produced by Spring Boot.
Result:   field-visit.photo-job.result.v1  (key = jobId), produced by this worker.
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


PhotoJobStage = Literal["QUALITY_CHECK"]
IssueCode = Annotated[str, Field(pattern=r"^[A-Z][A-Z_]{0,39}$")]


class PhotoJobRequest(_ContractModel):
    schemaVersion: Literal[1]
    jobId: str = Field(min_length=1, max_length=50)
    attemptNo: int = Field(ge=1)
    stage: PhotoJobStage
    photoFileId: int = Field(ge=1)
    objectKey: str = Field(min_length=1, max_length=500)
    contentType: str = Field(min_length=1, max_length=100)

    @field_validator("jobId", "objectKey", "contentType")
    @classmethod
    def reject_blank(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("must not be blank")
        return value


class _PhotoJobResult(_ContractModel):
    schemaVersion: Literal[1] = 1
    jobId: str = Field(min_length=1, max_length=50)
    attemptNo: int = Field(ge=1)
    stage: PhotoJobStage = "QUALITY_CHECK"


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


class PhotoJobCompletedResult(_PhotoJobResult):
    status: Literal["COMPLETED"] = "COMPLETED"
    completedAt: datetime
    quality: PhotoQualityPayload

    @field_validator("completedAt")
    @classmethod
    def timestamp_has_timezone(cls, value: datetime) -> datetime:
        return _require_timezone(value)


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
