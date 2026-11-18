package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

import java.util.Map;

/**
 * 관리자 단지 목록 조건. 값이 없는 조건은 거르지 않는다.
 *
 * @param keyword      단지명·주소·단지코드 부분 일치(대소문자 무시). null이면 전체
 * @param districtCode 시군구 코드 5자리
 * @param source       {@code KAPT}·{@code MANUAL}
 */
public record AdminApartmentSearchCondition(
        String keyword,
        String districtCode,
        ApartmentSource source,
        int page,
        int size
) {

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;
    private static final int MAX_KEYWORD_LENGTH = 100;

    public static AdminApartmentSearchCondition of(
            String keyword,
            String districtCode,
            String source,
            Integer page,
            Integer size
    ) {
        String normalizedKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        if (normalizedKeyword != null && normalizedKeyword.length() > MAX_KEYWORD_LENGTH) {
            throw invalid("keyword", "검색어는 100자 이하로 입력해 주세요.");
        }
        String normalizedDistrictCode = districtCode == null || districtCode.isBlank() ? null : districtCode.trim();
        if (normalizedDistrictCode != null && !normalizedDistrictCode.matches("[0-9]{5}")) {
            throw invalid("districtCode", "시군구 코드는 숫자 5자리여야 합니다.");
        }
        ApartmentSource normalizedSource = null;
        if (source != null && !source.isBlank()) {
            try {
                normalizedSource = ApartmentSource.valueOf(source.trim());
            } catch (IllegalArgumentException exception) {
                throw invalid("source", "출처는 KAPT 또는 MANUAL이어야 합니다.");
            }
        }
        int normalizedPage = page == null ? 0 : page;
        if (normalizedPage < 0) {
            throw invalid("page", "페이지 번호는 0 이상이어야 합니다.");
        }
        int normalizedSize = size == null ? DEFAULT_SIZE : size;
        if (normalizedSize < 1 || normalizedSize > MAX_SIZE) {
            throw invalid("size", "페이지 크기는 1 이상 100 이하이어야 합니다.");
        }
        return new AdminApartmentSearchCondition(
                normalizedKeyword, normalizedDistrictCode, normalizedSource, normalizedPage, normalizedSize
        );
    }

    public long offset() {
        return (long) page * size;
    }

    private static BusinessException invalid(String field, String reason) {
        return new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of("field", field, "reason", reason));
    }
}
