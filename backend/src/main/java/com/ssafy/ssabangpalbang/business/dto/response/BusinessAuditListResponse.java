package com.ssafy.ssabangpalbang.business.dto.response;

import java.util.List;

public record BusinessAuditListResponse(List<BusinessAuditResponse> items, int page, int size, long totalElements,
                                        boolean hasNext) {
}
