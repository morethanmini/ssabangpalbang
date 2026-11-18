package com.ssafy.ssabangpalbang.fieldvisit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

/**
 * BE-076/AI-005 사진 초안의 항목 추천 한 건. 서버가 준 후보 항목만 저장하며, 확정은 사용자가 일괄 적용으로 한다.
 */
@Entity
@Table(name = "field_photo_draft_suggestion")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FieldPhotoDraftSuggestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "draft_id", nullable = false, updatable = false)
    private Long draftId;

    @Column(name = "observation_id", nullable = false, updatable = false, length = 50)
    private String observationId;

    /** 내 체크리스트 항목 추천이면 채운다. 전체 목록 항목 추천이면 null이고 {@link #itemCode}를 쓴다. */
    @Column(name = "checklist_item_id", updatable = false)
    private Long checklistItemId;

    @Column(name = "item_code", updatable = false, length = 64)
    private String itemCode;

    @Column(name = "observation_text", nullable = false, updatable = false, length = 2000)
    private String observationText;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @Column(name = "uncertainty", nullable = false, updatable = false, length = 10)
    private String uncertainty;

    @Column(name = "display_order", nullable = false, updatable = false)
    private int displayOrder;

    public static FieldPhotoDraftSuggestion of(
            Long draftId,
            String observationId,
            Long checklistItemId,
            String observationText,
            String reason,
            String uncertainty,
            int displayOrder
    ) {
        FieldPhotoDraftSuggestion suggestion = new FieldPhotoDraftSuggestion();
        suggestion.draftId = Objects.requireNonNull(draftId);
        suggestion.observationId = Objects.requireNonNull(observationId);
        suggestion.checklistItemId = Objects.requireNonNull(checklistItemId);
        suggestion.observationText = Objects.requireNonNull(observationText);
        suggestion.reason = reason;
        suggestion.uncertainty = Objects.requireNonNull(uncertainty);
        suggestion.displayOrder = displayOrder;
        return suggestion;
    }

    /** 전체 목록 항목 추천. 사용자가 고르면 앱이 항목을 추가한 뒤 받은 ID로 적용한다. */
    public static FieldPhotoDraftSuggestion ofCatalog(
            Long draftId,
            String observationId,
            String itemCode,
            String observationText,
            String reason,
            String uncertainty,
            int displayOrder
    ) {
        FieldPhotoDraftSuggestion suggestion = new FieldPhotoDraftSuggestion();
        suggestion.draftId = Objects.requireNonNull(draftId);
        suggestion.observationId = Objects.requireNonNull(observationId);
        suggestion.itemCode = Objects.requireNonNull(itemCode);
        suggestion.observationText = Objects.requireNonNull(observationText);
        suggestion.reason = reason;
        suggestion.uncertainty = Objects.requireNonNull(uncertainty);
        suggestion.displayOrder = displayOrder;
        return suggestion;
    }

    public boolean isInChecklist() {
        return checklistItemId != null;
    }
}
