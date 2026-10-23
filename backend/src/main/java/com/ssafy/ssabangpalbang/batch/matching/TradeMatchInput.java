package com.ssafy.ssabangpalbang.batch.matching;

/**
 * 매칭에 쓰는 실거래 1건의 필드. 값은 국토부 실거래 API 원문 그대로 넘긴다(정규화는 매처가 한다).
 *
 * @param sggCd        시군구 코드 5자리
 * @param umdCd        법정동 코드 5자리. {@code sggCd + umdCd}가 10자리 법정동코드다
 * @param umdNm        법정동 이름(단지명 정규화의 동 접두 제거에 쓴다)
 * @param aptNm        단지명
 * @param aptSeq       단지 일련번호(수동 규칙에만 쓴다)
 * @param aptDong      동. 없으면 null 또는 빈 문자열
 * @param roadNm       도로명
 * @param roadNmBonbun 건물 본번(예: {@code 00314})
 * @param roadNmBubun  건물 부번(예: {@code 00000})
 */
public record TradeMatchInput(
        String sggCd,
        String umdCd,
        String umdNm,
        String aptNm,
        String aptSeq,
        String aptDong,
        String roadNm,
        String roadNmBonbun,
        String roadNmBubun
) {
}
