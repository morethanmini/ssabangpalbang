package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

/** 수동 매칭 규칙을 적용할 수 없는 사유(S15P31F104-207 미리보기 {@code blockReason}). */
public enum MatchRuleBlockReason {

    /** 이 aptSeq(+동)으로 다른 아파트에 저장된 거래가 있다. 기존 거래 재매칭(226) 경로가 필요하다 */
    EXISTING_TRANSACTIONS_AFFECTED,
    /** 동 규칙인데 이 규칙으로 다시 매칭될 PENDING 결손이 없다 */
    NOTHING_TO_COVER
}
