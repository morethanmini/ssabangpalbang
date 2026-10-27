package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

import java.util.Map;

/**
 * 관리자 실거래 조회 파라미터 정규화·검증(S15P31F104-207). 빈 값은 null(거르지 않음)이고, 형식이 다르면
 * {@code 400 COMMON_INVALID_REQUEST}({@code data}: {@code field}, {@code reason})다. 223 목록 조건과 같은 규칙이다.
 */
final class AdminTransactionQueryParameters {

    static final int DEFAULT_SIZE = 20;
    static final int MAX_SIZE = 100;
    private static final String YEAR_MONTH = "[0-9]{4}(0[1-9]|1[0-2])";

    private AdminTransactionQueryParameters() {
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static String districtCode(String value) {
        String normalized = blankToNull(value);
        if (normalized != null && !normalized.matches("[0-9]{5}")) {
            throw invalid("districtCode", "시군구 코드는 숫자 5자리여야 합니다.");
        }
        return normalized;
    }

    static String reasonCode(String value) {
        String normalized = blankToNull(value);
        if (normalized == null) {
            return null;
        }
        try {
            return GapReasonCode.valueOf(normalized).name();
        } catch (IllegalArgumentException exception) {
            throw invalid("reasonCode", "사유는 APARTMENT_NOT_FOUND, AMBIGUOUS_MATCH, REVIEW_REQUIRED, INVALID_FIELD, PARSE_ERROR 중 하나여야 합니다.");
        }
    }

    static String aptSeq(String value) {
        String normalized = blankToNull(value);
        if (normalized != null && normalized.length() > 20) {
            throw invalid("aptSeq", "aptSeq는 20자 이하여야 합니다.");
        }
        return normalized;
    }

    static String aptDong(String value) {
        String normalized = blankToNull(value);
        if (normalized != null && normalized.length() > 30) {
            throw invalid("aptDong", "aptDong은 30자 이하여야 합니다.");
        }
        return normalized;
    }

    static String yearMonth(String field, String value) {
        String normalized = blankToNull(value);
        if (normalized != null && !normalized.matches(YEAR_MONTH)) {
            throw invalid(field, field + "은 yyyyMM 형식이어야 합니다.");
        }
        return normalized;
    }

    static int page(Integer value) {
        int page = value == null ? 0 : value;
        if (page < 0) {
            throw invalid("page", "페이지 번호는 0 이상이어야 합니다.");
        }
        return page;
    }

    static int size(Integer value) {
        int size = value == null ? DEFAULT_SIZE : value;
        if (size < 1 || size > MAX_SIZE) {
            throw invalid("size", "페이지 크기는 1 이상 100 이하이어야 합니다.");
        }
        return size;
    }

    static int totalPages(long total, int size) {
        return (int) ((total + size - 1) / size);
    }

    static BusinessException invalid(String field, String reason) {
        return new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of("field", field, "reason", reason));
    }
}
