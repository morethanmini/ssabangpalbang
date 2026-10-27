package com.ssafy.ssabangpalbang.apartment.admin.relink.domain;

/**
 * 연결 검수 상태(S15P31F104-226). {@link #STALE}은 저장하지 않는다: {@code CONFIRMED}의 확인 당시 근거(매처 버전, 적용 규칙 id,
 * 그 aptSeq 원문 최대 id)가 지금 값과 다르면 조회 때 STALE로 보여 준다(재검수 필요).
 */
public enum LinkReviewStatus {
    UNREVIEWED,
    CONFIRMED,
    ON_HOLD,
    STALE;

    /** PUT으로 저장할 수 있는 값인지. */
    public boolean storable() {
        return this != STALE;
    }
}
