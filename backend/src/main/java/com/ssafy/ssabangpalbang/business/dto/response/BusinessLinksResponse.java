package com.ssafy.ssabangpalbang.business.dto.response;

/** 이 업체에 연결된, 삭제되지 않은 콘텐츠 수. 상태와 무관하게 센다. */
public record BusinessLinksResponse(long campaigns, long partnerProfiles, long brokerOffices, long listings) {
}
