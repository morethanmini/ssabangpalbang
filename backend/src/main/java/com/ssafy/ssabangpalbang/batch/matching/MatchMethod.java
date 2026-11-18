package com.ssafy.ssabangpalbang.batch.matching;

/**
 * {@code apartment_transaction.match_method}. 값은 V38 CHECK {@code ck_apartment_transaction_match_method}와 같다.
 * 선언 순서가 매칭 순서다.
 */
public enum MatchMethod {
    MANUAL_RULE,
    ROAD_ADDRESS,
    NAME,
    NAME_PARTIAL
}
