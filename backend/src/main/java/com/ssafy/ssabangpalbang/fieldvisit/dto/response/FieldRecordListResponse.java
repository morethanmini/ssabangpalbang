package com.ssafy.ssabangpalbang.fieldvisit.dto.response;

import com.ssafy.ssabangpalbang.fieldvisit.domain.VoiceSourceSpan;

import java.time.OffsetDateTime;
import java.util.List;

public record FieldRecordListResponse(
        Long studyId,
        Long sessionId,
        boolean readOnly,
        ChecklistItemSummary checklistItem,
        List<RecordItem> content,
        String nextCursor,
        boolean hasNext
) {
    public record ChecklistItemSummary(
            Long checklistItemId,
            String category,
            String title,
            String subtitle
    ) {
    }

    public record RecordItem(
            Long sourceId,
            Long checklistItemId,
            String sourceType,
            String textContent,
            FieldRecordCreateResponse.PhotoInfo photo,
            String sttStatus,
            Author author,
            boolean isMine,
            boolean canEdit,
            boolean canDelete,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            VoiceSource voiceSource
    ) {
    }

    /**
     * FE-007 음성 분배로 만든 기록의 출처. 직접 쓴 기록은 null.
     *
     * @param recordId      출처 STT 기록 id
     * @param sourceChanged 반영한 뒤 출처 STT 문장이 고쳐졌거나 지워졌으면 true(범위가 더는 맞지 않을 수 있다)
     */
    public record VoiceSource(
            Long recordId,
            boolean sourceChanged,
            List<VoiceSourceSpan> spans
    ) {
    }

    public record Author(
            Long memberId,
            String nickname,
            String selectedCharacterId
    ) {
    }
}
