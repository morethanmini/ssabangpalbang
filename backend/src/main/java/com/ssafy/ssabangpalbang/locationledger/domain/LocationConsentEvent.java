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
 * 위치정보 이용 동의·철회 이력(BE-032, V101). 행을 고치지 않고 쌓기만 한다(DB 트리거가 UPDATE를 막는다).
 * 현재 상태는 회원의 가장 최근 행이다. 탈퇴 파기 때 회원 단위로 삭제된다.
 */
@Getter
@Entity
@Immutable
@Table(name = "location_consent_event")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LocationConsentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false, updatable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 10)
    private LocationConsentEventType eventType;

    @Column(name = "notice_version", nullable = false, updatable = false, length = 40)
    private String noticeVersion;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    public static LocationConsentEvent agreed(Long memberId, String noticeVersion, Instant occurredAt) {
        return create(memberId, LocationConsentEventType.AGREED, noticeVersion, occurredAt);
    }

    public static LocationConsentEvent withdrawn(Long memberId, String noticeVersion, Instant occurredAt) {
        return create(memberId, LocationConsentEventType.WITHDRAWN, noticeVersion, occurredAt);
    }

    public boolean isAgreed() {
        return eventType == LocationConsentEventType.AGREED;
    }

    private static LocationConsentEvent create(
            Long memberId,
            LocationConsentEventType eventType,
            String noticeVersion,
            Instant occurredAt
    ) {
        LocationConsentEvent event = new LocationConsentEvent();
        event.memberId = Objects.requireNonNull(memberId, "memberId");
        event.eventType = Objects.requireNonNull(eventType, "eventType");
        event.noticeVersion = Objects.requireNonNull(noticeVersion, "noticeVersion");
        event.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        return event;
    }
}
