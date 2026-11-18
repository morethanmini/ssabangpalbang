package com.ssafy.ssabangpalbang.apartment.dto.response;

import com.ssafy.ssabangpalbang.apartment.domain.ApartmentTransaction;

import java.time.LocalDate;

public record ApartmentTransactionResponse(
        Long transactionId,
        LocalDate dealDate,
        Long price,
        String priceUnit,
        Double exclusiveArea,
        Integer floor,
        String dealType,
        String areaUnit
) {

    public static final String PRICE_UNIT = "TEN_THOUSAND_KRW";
    public static final String AREA_UNIT = "SQUARE_METER";
    /** 현재 적재되는 실거래는 매매뿐이다(국토부 아파트 매매 실거래 API). */
    public static final String DEAL_TYPE_SALE = "SALE";

    public ApartmentTransactionResponse(
            Long transactionId,
            LocalDate dealDate,
            Long price,
            String priceUnit,
            Double exclusiveArea,
            Integer floor
    ) {
        this(transactionId, dealDate, price, priceUnit, exclusiveArea, floor,
                DEAL_TYPE_SALE, AREA_UNIT);
    }

    public static ApartmentTransactionResponse from(ApartmentTransaction transaction) {
        return new ApartmentTransactionResponse(
                transaction.getId(),
                transaction.getDealDate(),
                transaction.getPrice(),
                PRICE_UNIT,
                transaction.getExclusiveArea() == null
                        ? null : transaction.getExclusiveArea().doubleValue(),
                transaction.getFloor()
        );
    }
}
