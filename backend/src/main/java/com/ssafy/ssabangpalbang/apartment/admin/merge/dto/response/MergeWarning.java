package com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response;

/**
 * 병합 미리보기 경고(S15P31F104-238). 병합을 막지 않는 안내다.
 *
 * @param code    {@code REPORT_IN_PROGRESS}, {@code DELETED_MATCH_RULE_MOVED}, {@code UNFINISHED_RELINK}, {@code INGEST_RUNNING}.
 *                수동 단지 흡수 금지(2026-10-26 D1) 뒤로 {@code REPRESENTATIVE_MANUAL}·{@code ABSORBED_MANUAL}은 나오지 않는다
 * @param message 관리자에게 보여 줄 설명
 */
public record MergeWarning(String code, String message) {

    public static final String REPORT_IN_PROGRESS = "REPORT_IN_PROGRESS";
    public static final String DELETED_MATCH_RULE_MOVED = "DELETED_MATCH_RULE_MOVED";
    /** 흡수 아파트를 목표로 한 미완료 재연결(RUNNING·PARTIAL·FAILED)이 있다(2026-10-26 검토 238 m2). */
    public static final String UNFINISHED_RELINK = "UNFINISHED_RELINK";
    public static final String INGEST_RUNNING = "INGEST_RUNNING";
}
