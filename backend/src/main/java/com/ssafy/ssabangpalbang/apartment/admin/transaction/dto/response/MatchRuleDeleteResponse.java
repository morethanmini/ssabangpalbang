package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

/**
 * 수동 매칭 규칙 삭제 결과(S15P31F104-207, D2 {@code ApartmentMatchRuleDeletionService}).
 *
 * @param status               {@code DELETED} 또는 {@code ALREADY_DELETED}(아무것도 바꾸지 않음)
 * @param detachedTransactions 단지에서 떼어내 PENDING 결손으로 남긴 저장 거래 수
 */
public record MatchRuleDeleteResponse(long ruleId, String status, int detachedTransactions) {
}
