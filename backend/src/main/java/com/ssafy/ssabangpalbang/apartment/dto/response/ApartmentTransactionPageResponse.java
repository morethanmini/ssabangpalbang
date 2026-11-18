package com.ssafy.ssabangpalbang.apartment.dto.response;

import com.ssafy.ssabangpalbang.apartment.dto.request.ApartmentTransactionSearchCondition;
import com.ssafy.ssabangpalbang.global.response.PageResponse;

import java.util.List;

/**
 * {@link PageResponse}와 같은 필드에 적용 조건({@code criteria})만 더한 실거래 목록 응답.
 * 기존 클라이언트가 읽던 필드는 그대로다.
 */
public record ApartmentTransactionPageResponse(
        List<ApartmentTransactionResponse> content,
        long totalElements,
        int page,
        int size,
        int totalPages,
        ApartmentTransactionCriteria criteria
) {

    public static ApartmentTransactionPageResponse of(
            PageResponse<ApartmentTransactionResponse> page,
            ApartmentTransactionSearchCondition condition
    ) {
        return new ApartmentTransactionPageResponse(
                page.content(),
                page.totalElements(),
                page.page(),
                page.size(),
                page.totalPages(),
                ApartmentTransactionCriteria.from(condition)
        );
    }
}
