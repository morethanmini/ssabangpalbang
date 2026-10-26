package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

/**
 * 결손 제외 규칙 생성 결과(S15P31F104-207).
 *
 * @param created     새로 만들었으면 true, 같은 대상의 살아 있는 규칙이 이미 있으면 false(그 규칙 id)
 * @param ignoredGaps IGNORED로 바꾼 PENDING 결손 수(이미 있던 규칙이면 0)
 */
public record ExclusionCreateResponse(long exclusionId, boolean created, int ignoredGaps) {
}
