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
 * BE-076/AI-004 사진 초안의 관찰문 한 건. AI-005 항목 추천 요청을 이 표에서 만들고, 제안의 관찰 ID를 검증한다.
 */
@Entity
@Table(name = "field_photo_draft_observation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FieldPhotoDraftObservation {

    public static final int MAX_ID_LENGTH = 50;
    public static final int MAX_TEXT_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "draft_id", nullable = false, updatable = false)
    private Long draftId;

    @Column(name = "observation_id", nullable = false, updatable = false, length = MAX_ID_LENGTH)
    private String observationId;

    @Column(name = "observation_text", nullable = false, updatable = false, length = MAX_TEXT_LENGTH)
    private String observationText;

    @Column(name = "display_order", nullable = false, updatable = false)
    private int displayOrder;

    public static FieldPhotoDraftObservation of(Long draftId, String observationId, String text, int displayOrder) {
        FieldPhotoDraftObservation observation = new FieldPhotoDraftObservation();
        observation.draftId = Objects.requireNonNull(draftId);
        observation.observationId = Objects.requireNonNull(observationId);
        observation.observationText = Objects.requireNonNull(text);
        observation.displayOrder = displayOrder;
        return observation;
    }
}
