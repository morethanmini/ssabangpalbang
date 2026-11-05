package com.ssafy.ssabangpalbang.locationledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.Objects;

/**
 * 위치정보 이용·제공사실 확인자료 원장 1행(BE-032, V101).
 *
 * <p>서버가 사용자 실제 좌표를 받아 처리한 결과를 남긴다. 좌표·좌표 해시·거리·정확도·주소는 넣지 않는다.
 * append-only라 이 엔티티에는 상태 변경 메서드가 없고, DB 트리거가 UPDATE를 항상 막고 DELETE·TRUNCATE는 파기 작업·데모 리셋이
 * 켠 트랜잭션에서만 허용한다.
 */
@Getter
@Entity
@Immutable
@Table(name = "location_usage_ledger")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LocationUsageRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false, updatable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 40)
    private LocationUsagePurpose purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_type", nullable = false, updatable = false, length = 10)
    private LocationProcessingType processingType;

    /** PROVIDE일 때만 채운다. 지금은 USE만 기록하므로 항상 비어 있다(Q3c). */
    @Column(updatable = false, length = 40)
    private String recipient;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private LocationUsageOutcome outcome;

    @Column(name = "study_id", updatable = false)
    private Long studyId;

    @Column(name = "field_session_id", updatable = false)
    private Long fieldSessionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "consent_state", nullable = false, updatable = false, length = 10)
    private LocationConsentState consentState;

    @Column(name = "consent_event_id", updatable = false)
    private Long consentEventId;

    @Column(name = "consent_version", updatable = false, length = 40)
    private String consentVersion;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** 서버 안에서 위치를 쓴 기록(처리 유형 USE). */
    public static LocationUsageRecord use(
            Long memberId,
            LocationUsagePurpose purpose,
            LocationUsageOutcome outcome,
            Long studyId,
            Long fieldSessionId,
            LocationConsentSnapshot consent,
            Instant occurredAt
    ) {
        Objects.requireNonNull(consent, "consent");
        LocationUsageRecord record = new LocationUsageRecord();
        record.memberId = Objects.requireNonNull(memberId, "memberId");
        record.purpose = Objects.requireNonNull(purpose, "purpose");
        record.processingType = LocationProcessingType.USE;
        record.outcome = Objects.requireNonNull(outcome, "outcome");
        record.studyId = studyId;
        record.fieldSessionId = fieldSessionId;
        record.consentState = consent.state();
        record.consentEventId = consent.eventId();
        record.consentVersion = consent.version();
        record.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        return record;
    }
}
