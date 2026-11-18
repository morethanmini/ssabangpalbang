package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

/**
 * 수동 매칭 규칙 삭제 미리보기(S15P31F104-207).
 *
 * @param deleted              이미 지운 규칙이면 true(삭제해도 바뀌는 것이 없다)
 * @param attachedTransactions 지금 삭제하면 단지에서 떼어내 결손(PENDING)으로 돌아갈 저장 거래 수
 */
public record MatchRuleDeletePreviewResponse(long ruleId, boolean deleted, int attachedTransactions) {
}
