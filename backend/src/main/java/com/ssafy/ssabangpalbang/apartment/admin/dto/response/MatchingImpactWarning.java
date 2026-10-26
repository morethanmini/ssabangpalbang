package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

/**
 * 수동 단지 수정·{@code confirmDistinct} 등록으로 다음 수집에서 매칭이 바뀔 수 있는 저장 거래 경고(2026-10-26 결정 D1). 막지 않는다.
 *
 * <p>같은 시군구의 자동 매칭 저장 거래(수동 규칙 거래 제외)를 원문으로 변경 전·후 스냅샷에 각각 매칭해, 연결 아파트가 달라지는 거래를
 * 센다. 원문이 없는 거래는 이 단지에 붙어 있고 그 매칭 방식의 키(도로명 키 또는 법정동+단지명 키)가 바뀌면 센다.
 *
 * @param code                  {@code MATCHING_MAY_CHANGE}
 * @param affectedTransactions  매칭이 바뀔 수 있는 저장 거래 수(아래 두 값의 합)
 * @param fromThisApartment     이 단지에 붙어 있는데 다른 단지·결손으로 바뀔 수 있는 수
 * @param fromOtherApartments   다른 단지에 붙어 있는데 이 단지 때문에 바뀌거나 모호해질 수 있는 수
 * @param withoutSource         원문이 없어 키 변경만으로 센 수({@code fromThisApartment}에 포함)
 * @param message               관리자 안내 문구
 */
public record MatchingImpactWarning(
        String code,
        int affectedTransactions,
        int fromThisApartment,
        int fromOtherApartments,
        int withoutSource,
        String message
) {

    public static final String MATCHING_MAY_CHANGE = "MATCHING_MAY_CHANGE";
}
