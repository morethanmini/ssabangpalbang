package com.ssafy.ssabangpalbang.apartment.dto.request;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

public record ApartmentTransactionSearchCondition(
        BigDecimal areaMin,
        BigDecimal areaMax,
        LocalDate startDate,
        LocalDate endDate,
        TransactionSort sort
) {

    private static final BigDecimal AREA_TOLERANCE = new BigDecimal("0.05");
    private static final int MIN_YEAR = 1988;
    private static final LocalDate MIN_DATE = LocalDate.of(MIN_YEAR, 1, 1);

    public static ApartmentTransactionSearchCondition of(
            Double exclusiveArea,
            Integer year,
            String sort,
            LocalDate today
    ) {
        return of(exclusiveArea, year, null, null, sort, today);
    }

    /**
     * 실거래 조회 조건의 공통 규칙이다. 상세 화면과 후속 챗봇이 같은 규칙을 쓴다.
     * 기간은 연도({@code year}) 또는 시작·종료일({@code fromDate}·{@code toDate}) 중 하나로만 받으며
     * 양 끝을 포함한다. 한쪽 날짜만 주면 다른 쪽은 1988-01-01 또는 오늘로 채운다.
     */
    public static ApartmentTransactionSearchCondition of(
            Double exclusiveArea,
            Integer year,
            LocalDate fromDate,
            LocalDate toDate,
            String sort,
            LocalDate today
    ) {
        BigDecimal areaMin = null;
        BigDecimal areaMax = null;
        if (exclusiveArea != null) {
            if (!Double.isFinite(exclusiveArea) || exclusiveArea <= 0) {
                throw new BusinessException(
                        ErrorCode.APARTMENT_TRANSACTION_AREA_INVALID,
                        Map.of("field", "exclusiveArea", "reason", "전용면적은 0보다 커야 합니다.")
                );
            }
            BigDecimal area = BigDecimal.valueOf(exclusiveArea);
            areaMin = area.subtract(AREA_TOLERANCE);
            areaMax = area.add(AREA_TOLERANCE);
        }

        LocalDate startDate = null;
        LocalDate endDate = null;
        boolean periodGiven = fromDate != null || toDate != null;
        if (year != null && periodGiven) {
            throw periodInvalid("year", "연도와 시작·종료일은 함께 쓸 수 없습니다.");
        }
        if (year != null) {
            if (year < MIN_YEAR || year > today.getYear()) {
                throw new BusinessException(
                        ErrorCode.APARTMENT_TRANSACTION_YEAR_INVALID,
                        Map.of("field", "year", "reason",
                                MIN_YEAR + "년부터 " + today.getYear() + "년까지만 조회할 수 있습니다.")
                );
            }
            startDate = LocalDate.of(year, 1, 1);
            endDate = LocalDate.of(year, 12, 31);
        }
        if (periodGiven) {
            startDate = fromDate == null ? MIN_DATE : fromDate;
            endDate = toDate == null ? today : toDate;
            if (startDate.isBefore(MIN_DATE)) {
                throw periodInvalid("fromDate", MIN_DATE + "부터 조회할 수 있습니다.");
            }
            if (endDate.isAfter(today)) {
                throw periodInvalid("toDate", "미래 날짜는 조회할 수 없습니다.");
            }
            if (startDate.isAfter(endDate)) {
                throw periodInvalid("fromDate", "시작일은 종료일보다 늦을 수 없습니다.");
            }
        }

        return new ApartmentTransactionSearchCondition(
                areaMin, areaMax, startDate, endDate, TransactionSort.from(sort)
        );
    }

    private static BusinessException periodInvalid(String field, String reason) {
        return new BusinessException(
                ErrorCode.APARTMENT_TRANSACTION_PERIOD_INVALID,
                Map.of("field", field, "reason", reason)
        );
    }
}
