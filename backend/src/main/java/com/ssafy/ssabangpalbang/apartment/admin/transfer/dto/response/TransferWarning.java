package com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response;

/**
 * 수동 단지 이관 미리보기 경고(2026-10-26 결정 D1). 이관을 막지 않는 안내다.
 *
 * @param code    {@code OTHER_APARTMENT_TRANSACTIONS_MOVED}, {@code TRANSACTIONS_NOT_TO_TARGET},
 *                {@code TRANSACTIONS_WITHOUT_APT_SEQ}, {@code DELETED_MATCH_RULES_DISCARDED}, {@code REPORT_IN_PROGRESS},
 *                {@code UNFINISHED_RELINK}, {@code INGEST_RUNNING}
 * @param message 관리자에게 보여 줄 설명
 */
public record TransferWarning(String code, String message) {

    /** 규칙이 aptSeq(+동) 전체에 걸려 다른 아파트에 붙어 있던 거래도 옮겨진다. */
    public static final String OTHER_APARTMENT_TRANSACTIONS_MOVED = "OTHER_APARTMENT_TRANSACTIONS_MOVED";
    /** 수동 단지 거래 중 대상이 아닌 곳(다른 동 규칙의 아파트·결손)으로 갈 거래가 있다. */
    public static final String TRANSACTIONS_NOT_TO_TARGET = "TRANSACTIONS_NOT_TO_TARGET";
    /** aptSeq가 없는 거래(재적재 전 행)는 규칙 없이 대상 아파트로 바로 옮긴다. */
    public static final String TRANSACTIONS_WITHOUT_APT_SEQ = "TRANSACTIONS_WITHOUT_APT_SEQ";
    /**
     * 수동 단지를 가리키던 지운 수동 매칭 규칙(이번 {@code RULE_UPDATE}로 지워질 옛 규칙 포함)을 대상으로 옮기지 않고 삭제한다(건수는
     * 메시지와 {@code deletions.apartment_match_rule}). 2026-10-26 round1 N1에서 {@code DELETED_MATCH_RULE_MOVED}를 대신한다.
     */
    public static final String DELETED_MATCH_RULES_DISCARDED = "DELETED_MATCH_RULES_DISCARDED";
    public static final String REPORT_IN_PROGRESS = "REPORT_IN_PROGRESS";
    public static final String UNFINISHED_RELINK = "UNFINISHED_RELINK";
    public static final String INGEST_RUNNING = "INGEST_RUNNING";
}
