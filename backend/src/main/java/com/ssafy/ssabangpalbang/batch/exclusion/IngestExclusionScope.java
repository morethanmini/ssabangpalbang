package com.ssafy.ssabangpalbang.batch.exclusion;

/**
 * 결손 제외 규칙 범위({@code ingest_exclusion_rule.scope}, S15P31F104-207). 값은 V71 CHECK와 같다.
 */
public enum IngestExclusionScope {

    /** 실거래 1건: {@code gap_key}(dedup_key 또는 {@code RAW:} 키)가 같은 거래 */
    TRANSACTION,
    /** 단지: {@code aptSeq}가 같은 거래. {@code aptDong}이 빈 문자열이면 단지 전체, 아니면 그 동만 */
    COMPLEX
}
