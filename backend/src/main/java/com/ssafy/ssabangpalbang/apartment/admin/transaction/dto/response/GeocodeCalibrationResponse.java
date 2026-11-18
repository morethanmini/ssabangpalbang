package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import java.util.Map;

/**
 * 거리 추천 보정 측정(T-CAL) 집계. 표본 = 캐시가 있고 저장 거래가 단지 1개에만 연결된 aptSeq(그 단지가 정답). 주소·단지명은 담지 않는다.
 * 순위 값은 현재 반경 상한 기준이고 {@code correctDistanceMeters}는 상한과 무관한 분포다. 거리·순위 값은 {@code GEOCODED} 표본만 센다.
 *
 * @param byStatus                     캐시 상태별 표본 수(5개 키 모두)
 * @param correctOutsideLegalDong      정답 단지 법정동 ≠ 대표 법정동
 * @param rank1                        정답이 1위(rank2·rank3도 같은 방식)
 * @param beyondTop3WithinRadius       정답이 반경 안이지만 4위 이하
 * @param beyondRadius                 정답이 대표 법정동 안이지만 반경 밖
 * @param rank1Tied                    1위가 거리 동률
 * @param rank1TiedCorrectByDongSeries 1위 동률 중 정답이 1위이고 동 번호 일치 건수가 동률 상대보다 많아 1위가 된 수
 * @param correctDistanceMeters        정답 단지까지 거리 분포(nearest-rank 백분위)
 * @param rank1GapMeters               정답이 1위일 때 2위와 거리 차 분포
 * @param buildYearDiffOfCorrect       정답 단지 준공연도 차 {@code "0","1","2","3+","null"}
 * @param buildingNamePresent          카카오 건물명이 있는 표본 수
 */
public record GeocodeCalibrationResponse(
        int sampleSize,
        Map<String, Integer> byStatus,
        int correctOutsideLegalDong,
        int rank1,
        int rank2,
        int rank3,
        int beyondTop3WithinRadius,
        int beyondRadius,
        int rank1Tied,
        int rank1TiedCorrectByDongSeries,
        DistancePercentiles correctDistanceMeters,
        GapPercentiles rank1GapMeters,
        Map<String, Integer> buildYearDiffOfCorrect,
        int buildingNamePresent
) {

    public record DistancePercentiles(Integer p50, Integer p90, Integer p95, Integer p99, Integer max) {
    }

    public record GapPercentiles(Integer p10, Integer p50) {
    }
}
