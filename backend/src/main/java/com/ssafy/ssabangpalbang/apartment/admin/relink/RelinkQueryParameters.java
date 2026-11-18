package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.LinkReviewStatus;
import com.ssafy.ssabangpalbang.apartment.admin.warning.SourceWarning;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkStatus;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 검수·재연결 조회 파라미터 정규화·검증(S15P31F104-226). 빈 값은 null(거르지 않음), 형식이 다르면
 * {@code 400 COMMON_INVALID_REQUEST}({@code data}: {@code field}, {@code reason})다. 207 조회 파라미터와 같은 규칙이다.
 */
final class RelinkQueryParameters {

    static final int DEFAULT_SIZE = 20;
    static final int MAX_SIZE = 100;

    private RelinkQueryParameters() {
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

    static String aptSeq(String value) {
        String normalized = blankToNull(value);
        if (normalized != null && normalized.length() > 20) {
            throw invalid("aptSeq", "aptSeq는 20자 이하여야 합니다.");
        }
        return normalized;
    }

    /** 아파트 id 필터. 없으면 null(거르지 않음), 1 미만이면 400. */
    static Long apartmentId(Long value) {
        if (value != null && value < 1) {
            throw invalid("apartmentId", "아파트 ID는 1 이상이어야 합니다.");
        }
        return value;
    }

    static String requiredAptSeq(String value) {
        String normalized = aptSeq(value);
        if (normalized == null) {
            throw invalid("aptSeq", "aptSeq를 입력해 주세요.");
        }
        return normalized;
    }

    /** 빈 값·생략은 ''(단지 전체). */
    static String aptDong(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() > 30) {
            throw invalid("aptDong", "aptDong은 30자 이하여야 합니다.");
        }
        return normalized;
    }

    static String matchMethod(String value) {
        return enumName("matchMethod", value, MatchMethod.class);
    }

    static String matcherVersion(String value) {
        String normalized = blankToNull(value);
        if (normalized != null && normalized.length() > 20) {
            throw invalid("matcherVersion", "matcherVersion은 20자 이하여야 합니다.");
        }
        return normalized;
    }

    static LinkReviewStatus reviewStatus(String value) {
        String name = enumName("reviewStatus", value, LinkReviewStatus.class);
        return name == null ? null : LinkReviewStatus.valueOf(name);
    }

    static SourceWarning warning(String value) {
        String name = enumName("warning", value, SourceWarning.class);
        return name == null ? null : SourceWarning.valueOf(name);
    }

    static String relinkStatus(String value) {
        return enumName("status", value, RelinkStatus.class);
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

    private static <E extends Enum<E>> String enumName(String field, String value, Class<E> type) {
        String normalized = blankToNull(value);
        if (normalized == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, normalized).name();
        } catch (IllegalArgumentException exception) {
            String allowed = Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.joining(", "));
            throw invalid(field, field + "는 " + allowed + " 중 하나여야 합니다.");
        }
    }
}
