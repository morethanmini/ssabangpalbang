package com.ssafy.ssabangpalbang.report.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldParticipantStatus;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSessionStatus;
import com.ssafy.ssabangpalbang.fieldvisit.stt.domain.SttStatus;
import com.ssafy.ssabangpalbang.media.domain.UploadStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

@Schema(description = "AI-004 정규화용 권위 있는 임장 원본 스냅샷")
public record ReportInputResponse(
        int schemaVersion,
        Long reportId,
        Long studyId,
        Long apartmentId,
        Long fieldSessionId,
        FieldSessionStatus sessionStatus,
        OffsetDateTime sessionStartedAt,
        OffsetDateTime sessionEndedAt,
        OffsetDateTime snapshotAt,
        List<Participant> participants,
        List<ChecklistItem> checklistItems,
        List<Long> authoritativeSourceIds,
        List<FieldRecord> fieldRecords,
        List<IncompleteSttJob> incompleteSttJobs
) {

    public static final int SCHEMA_VERSION = 1;

    public ReportInputResponse {
        participants = List.copyOf(participants);
        checklistItems = List.copyOf(checklistItems);
        authoritativeSourceIds = List.copyOf(authoritativeSourceIds);
        fieldRecords = List.copyOf(fieldRecords);
        incompleteSttJobs = List.copyOf(incompleteSttJobs);
    }

    public record Participant(
            Long fieldParticipantId,
            Long memberId,
            FieldParticipantStatus status,
            OffsetDateTime startedAt,
            OffsetDateTime endedAt
    ) {
    }

    public record ChecklistItem(
            Long checklistId,
            Long checklistItemId,
            Long memberId,
            boolean fallback,
            String category,
            String title,
            String subtitle,
            int displayOrder,
            boolean completed,
            OffsetDateTime completedAt
    ) {
    }

    public record FieldRecord(
            Long sourceId,
            Long sessionId,
            Long checklistItemId,
            Long authorId,
            FieldRecordSourceType sourceType,
            String textContent,
            SttStatus sttStatus,
            PhotoFile photoFile,
            OffsetDateTime deletedAt,
            OffsetDateTime recordedAt,
            OffsetDateTime updatedAt,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            PhotoObservation photoObservation
    ) {
    }

    /**
     * AI-006: 사진 초안 적용으로 만든 기록의 출처. 직접 쓴 기록에는 필드 자체가 없다.
     * 같은 draftId·observationId는 한 관찰을 여러 항목에 적용한 것이라 근거 하나로 센다.
     *
     * @param observationId 사용자가 추천 없이 직접 고른 항목이면 null
     * @param userEdited    TEXT 기록이 AI 관찰 원문과 다르면 true. PHOTO 기록·직접 고른 항목은 null
     */
    public record PhotoObservation(
            Long draftId,
            String observationId,
            String suggestionVersion,
            Long photoFileId,
            Boolean userEdited
    ) {
    }

    public record PhotoFile(
            Long fileId,
            String contentType,
            Long sizeBytes,
            UploadStatus uploadStatus,
            OffsetDateTime expiresAt,
            OffsetDateTime deletedAt
    ) {
    }

    public record IncompleteSttJob(
            String sttId,
            Long memberId,
            Long checklistItemId,
            SttStatus status,
            boolean retryable,
            String failCode,
            OffsetDateTime requestedAt
    ) {
    }
}
