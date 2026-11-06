package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 미매칭 aptSeq 묶음의 거리 추천(관리자 GET·POST 공용 {@code data}). 후보·근거는 조회 때 계산한다. 자동 연결은 하지 않는다.
 *
 * @param status                {@code NOT_GEOCODED}(캐시 없음) · {@code GEOCODED} · {@code NOT_FOUND} · {@code NO_ADDRESS} ·
 *                              {@code SKIPPED_NO_APARTMENT} · {@code FAILED}
 * @param stale                 캐시가 있고 지금 원문으로 계산한 대표 주소가 캐시와 다르거나, {@code SKIPPED_NO_APARTMENT}인데 지금 그 법정동에
 *                              단지가 있음
 * @param geocodeCalled         POST에서 이번 요청이 카카오를 불렀는지. GET은 항상 false
 * @param representative        지금 원문 기준 대표 값. 원문·결손이 하나도 없으면 null
 * @param geocode               {@code GEOCODED}일 때만
 * @param candidates            최대 3개. {@code GEOCODED}가 아니면 빈 목록
 * @param emptyReason           {@code GEOCODED}이고 후보 0개일 때 {@code NO_APARTMENT_IN_LEGAL_DONG} · {@code NONE_WITHIN_RADIUS}
 * @param nearestDistanceMeters {@code NONE_WITHIN_RADIUS}일 때 가장 가까운 단지 거리
 * @param hiddenTiedCount       3번째 후보와 1m 미만 차이로 잘린 후보 수
 * @param maxDistanceMeters     적용한 반경 상한
 * @param failure               {@code FAILED}일 때만
 */
public record GapRecommendationResponse(
        String aptSeq,
        String status,
        boolean stale,
        boolean geocodeCalled,
        Representative representative,
        Geocode geocode,
        List<Candidate> candidates,
        String emptyReason,
        Integer nearestDistanceMeters,
        int hiddenTiedCount,
        int maxDistanceMeters,
        Failure failure
) {

    /** GET 응답을 POST 응답으로 바꾼다(이번 요청의 카카오 호출 여부만 다르다). */
    public GapRecommendationResponse withGeocodeCalled(boolean called) {
        return new GapRecommendationResponse(aptSeq, status, stale, called, representative, geocode, candidates, emptyReason,
                nearestDistanceMeters, hiddenTiedCount, maxDistanceMeters, failure);
    }

    /**
     * @param addressKind      캐시가 채택한 주소 종류 {@code JIBUN}·{@code ROAD}({@code GEOCODED}일 때만)
     * @param numericDongCount 동 값이 숫자 3~4자리(끝 "동" 허용)인 원문 건수
     */
    public record Representative(
            String addressKind,
            String jibunAddress,
            Integer jibunCount,
            String roadAddress,
            Integer roadCount,
            int addressTotal,
            String legalDongCode,
            String legalDongName,
            String buildYear,
            int numericDongCount
    ) {
    }

    /** @param buildingName 카카오 건물명(참고용, 후보를 거르거나 정렬하지 않는다) */
    public record Geocode(
            double latitude,
            double longitude,
            String kakaoAddress,
            String buildingName,
            OffsetDateTime geocodedAt
    ) {
    }

    /**
     * 거리 추천 후보 1개와 근거.
     *
     * @param name                 {@code apartment.name} 원래 값
     * @param address              {@code apartment.address} 원래 값
     * @param source               {@code KAPT}·{@code MANUAL}
     * @param completionYearMonth  {@code yyyy-MM}
     * @param distanceMeters       대표 좌표 ↔ 단지 좌표 하버사인 거리(반올림)
     * @param distanceTied         반경 안 다른 후보와 거리 차 1m 미만
     * @param buildYearDiff        {@code |대표 buildYear − 준공연도|}. 둘 중 하나 없으면 null
     * @param complexNumber        단지명의 단지·차수 번호. 없거나 여러 개면 null
     * @param dongSeriesMatchCount 동 번호 앞자리가 {@code complexNumber}와 같은 원문 건수. {@code complexNumber}가 null이면 null
     * @param linkedTransactionCount 이 aptSeq로 이 단지에 저장된 거래 수
     * @param matcherCandidate     이 aptSeq PENDING 결손의 {@code candidateApartmentIds} 합집합에 있음
     * @param removedRule          이 aptSeq(어떤 동이든)의 삭제된 수동 규칙이 이 단지를 가리킴
     */
    public record Candidate(
            int rank,
            long apartmentId,
            String name,
            String address,
            String source,
            String legalDongCode,
            String dongName,
            String completionYearMonth,
            double latitude,
            double longitude,
            int distanceMeters,
            boolean distanceTied,
            Integer buildYearDiff,
            Integer complexNumber,
            Integer dongSeriesMatchCount,
            int linkedTransactionCount,
            boolean matcherCandidate,
            boolean removedRule
    ) {
    }

    /** @param errorCode {@code KAKAO_HTTP_{status}} 또는 {@code KAKAO_IO} */
    public record Failure(String errorCode, int attemptCount, OffsetDateTime attemptedAt) {
    }
}
