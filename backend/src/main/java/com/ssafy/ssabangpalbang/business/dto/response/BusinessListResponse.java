package com.ssafy.ssabangpalbang.business.dto.response;

import java.util.List;

public record BusinessListResponse(List<BusinessResponse> items, int page, int size, long totalElements, boolean hasNext) {
}
