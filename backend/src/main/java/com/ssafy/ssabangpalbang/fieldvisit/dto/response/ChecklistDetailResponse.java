package com.ssafy.ssabangpalbang.fieldvisit.dto.response;

import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItemSource;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * GET /field-visit/checklist 응답 data다.
 */
public record ChecklistDetailResponse(
        Long studyId,
        Long sessionId,
        String participantStatus,
        boolean readOnly,
        ChecklistBody checklist
) {

    // FieldVisitFinishResponse.ChecklistBody 와 단순 클래스명이 같아 springdoc 스키마 키가
    // 충돌(상세 body 하위 categories/items/example 가 계약에서 누락)하므로 고유 이름을 부여한다.
    @Schema(name = "ChecklistDetailBody")
    public record ChecklistBody(
            Long checklistId,
            boolean isFallback,
            OffsetDateTime generatedAt,
            int completedCount,
            int totalCount,
            List<DetailCategoryResponse> categories,
            @Schema(description = "AI 생성 표시 상태(AI-014). 이 체크리스트를 만든 실행 기록이 없거나 "
                    + "isFallback과 맞지 않으면 state=UNKNOWN")
            AiGenerationResponse aiGeneration
    ) {

        /** AI 표시 상태 없이 만드는 기존 생성자(호환용). aiGeneration은 null이다. */
        public ChecklistBody(Long checklistId, boolean isFallback, OffsetDateTime generatedAt,
                             int completedCount, int totalCount,
                             List<DetailCategoryResponse> categories) {
            this(checklistId, isFallback, generatedAt, completedCount, totalCount, categories,
                    null);
        }
    }

    public record DetailCategoryResponse(
            String category,
            int completedCount,
            int totalCount,
            List<DetailItemResponse> items
    ) {
    }

    public record DetailItemResponse(
            Long checklistItemId,
            String title,
            String subtitle,
            String example,
            int displayOrder,
            boolean isCompleted,
            OffsetDateTime completedAt,
            int recordCount,
            RecordSummaryResponse recordSummary,
            String selectionReason,
            ChecklistItemSource itemSource
    ) {

        /** 출처를 모르는 기존 호출부와 호환한다. */
        public DetailItemResponse(Long checklistItemId, String title, String subtitle, String example,
                                  int displayOrder, boolean isCompleted, OffsetDateTime completedAt,
                                  int recordCount, RecordSummaryResponse recordSummary, String selectionReason) {
            this(checklistItemId, title, subtitle, example, displayOrder, isCompleted, completedAt,
                    recordCount, recordSummary, selectionReason, null);
        }
    }

    public record RecordSummaryResponse(
            int textCount,
            int photoCount,
            int sttCount
    ) {
        public static RecordSummaryResponse empty() {
            return new RecordSummaryResponse(0, 0, 0);
        }
    }
}
