package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

/**
 * 수동 매칭 규칙 적용 결과(S15P31F104-207).
 *
 * @param created   새로 만들었으면 true, 같은 규칙이 이미 있어 그 규칙을 돌려줬으면 false
 * @param reprocess 규칙 저장(커밋) 뒤 실행한 결손 재처리 결과
 */
public record MatchRuleApplyResponse(
        long ruleId,
        boolean created,
        ReprocessSummary reprocess
) {
}
