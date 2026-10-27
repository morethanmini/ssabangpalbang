package com.ssafy.ssabangpalbang.fieldvisit.admin.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 관리자 당일 임장 현황(MENTOR-11). 회원 식별자·개인 GPS·연락처는 어디에도 없고 단지 공개 좌표만 담는다.
 */
public record FieldVisitOverviewResponse(
        LocalDate date,
        OffsetDateTime generatedAt,
        Counts counts,
        List<Item> items,
        List<Marker> markers
) {

    public enum State { SCHEDULED, IN_PROGRESS, ENDED, CANCELED }

    public record Counts(int scheduled, int inProgress, int ended, int canceled) {
    }

    public record Item(
            long studyId,
            String studyTitle,
            State state,
            OffsetDateTime scheduledStartAt,
            OffsetDateTime sessionStartedAt,
            OffsetDateTime sessionEndedAt,
            long apartmentId,
            String apartmentName,
            String districtName,
            int activeParticipantCount,
            boolean startOverdue
    ) {
    }

    /** 단지 기준 마커. 좌표를 믿을 수 없으면 coordinateAvailable=false이고 latitude·longitude는 null이다. */
    public record Marker(
            long apartmentId,
            String apartmentName,
            boolean coordinateAvailable,
            Double latitude,
            Double longitude,
            Counts counts
    ) {
    }
}
