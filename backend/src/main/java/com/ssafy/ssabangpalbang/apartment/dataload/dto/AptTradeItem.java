package com.ssafy.ssabangpalbang.apartment.dataload.dto;

/**
 * 국토부 아파트 매매 실거래 API 항목 1건. 값은 앞뒤 공백을 제거한 원문이며, 빈 값은 null이다.
 *
 * @param aptDong         동({@code aptDong})
 * @param cancellationDay 해제 사유 발생일({@code cdealDay}, 예: {@code 26.09.20})
 * @param legalDongName   법정동 이름({@code umdNm})
 * @param jibun           지번({@code jibun}, S15P31F104-207 원문 보관용. 정규화·매칭·dedup_key에는 쓰지 않는다)
 * @param buildYear       건축연도({@code buildYear}, 207 원문 보관용. 정규화·매칭·dedup_key에는 쓰지 않는다)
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
        String legalDongName,
        String jibun,
        String buildYear
) {

    /** 지번·건축연도 없이 만든다(207 이전 필드만 있는 payload·테스트 픽스처). */
    public AptTradeItem(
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
        this(
                aptName, aptSeq, dealYear, dealMonth, dealDay, dealAmount, exclusiveArea, floor,
                cancellationType, roadName, roadMainNumber, roadSubNumber, sigunguCode, legalDongCode,
                aptDong, cancellationDay, legalDongName, null, null
        );
    }
}
