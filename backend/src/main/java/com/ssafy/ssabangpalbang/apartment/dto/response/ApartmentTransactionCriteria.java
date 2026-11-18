package com.ssafy.ssabangpalbang.apartment.dto.response;

import com.ssafy.ssabangpalbang.apartment.dto.request.ApartmentTransactionSearchCondition;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 실거래 목록에 실제로 적용한 조회 조건. 면적은 요청값 ±0.05㎡, 기간은 양 끝을 포함한다.
 * 조건이 없으면 해당 값은 null이다.
 */
public record ApartmentTransactionCriteria(
        BigDecimal areaMin,
        BigDecimal areaMax,
        LocalDate fromDate,
        LocalDate toDate,
        String dealType,
        List<String> supportedDealTypes,
        String priceUnit,
        String areaUnit,
        String sort
) {

    public static ApartmentTransactionCriteria from(ApartmentTransactionSearchCondition condition) {
        return new ApartmentTransactionCriteria(
                condition.areaMin(),
                condition.areaMax(),
                condition.startDate(),
                condition.endDate(),
                ApartmentTransactionResponse.DEAL_TYPE_SALE,
                List.of(ApartmentTransactionResponse.DEAL_TYPE_SALE),
                ApartmentTransactionResponse.PRICE_UNIT,
                ApartmentTransactionResponse.AREA_UNIT,
                condition.sort().name()
        );
    }
}
