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

    @Column(name = "checklist_item_id", nullable = false, updatable = false)
    private Long checklistItemId;

    @Column(name = "observation_text", nullable = false, updatable = false, length = 2000)
    private String observationText;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @Column(name = "uncertainty", nullable = false, updatable = false, length = 10)
    private String uncertainty;

    @Column(name = "display_order", nullable = false, updatable = false)
    private int displayOrder;
}
