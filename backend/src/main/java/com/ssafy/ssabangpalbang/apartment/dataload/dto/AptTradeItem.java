package com.ssafy.ssabangpalbang.apartment.dataload.dto;

/**
 * 국토부 아파트 매매 실거래 API 항목 1건. 값은 앞뒤 공백을 제거한 원문이며, 빈 값은 null이다.
 *
 * @param aptDong         동({@code aptDong})
 * @param cancellationDay 해제 사유 발생일({@code cdealDay}, 예: {@code 26.09.20})
 * @param legalDongName   법정동 이름({@code umdNm})
 */
public record AptTradeItem(
        String aptName,
        String aptSeq,
        String dealYear,
        String dealMonth,
        String dealDay,
        String dealAmount,
        String exclusiveArea,
        String floor,
        String cancellationType,
        String roadName,
        String roadMainNumber,
        String roadSubNumber,
        String sigunguCode,
        String legalDongCode,
        String aptDong,
        String cancellationDay,
        String legalDongName
) {
}
