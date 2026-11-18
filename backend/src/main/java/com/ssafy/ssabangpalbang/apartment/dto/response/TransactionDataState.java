package com.ssafy.ssabangpalbang.apartment.dto.response;

/**
 * 실거래 자료 수집 상태(BE-005). 위에서부터 먼저 맞는 값 하나다.
 */
public enum TransactionDataState {
    /** 수집 대상 기간 시작 이후 어떤 계약월의 가장 최근 수집 시도가 실패했다. 성공 이력이 없어도 실패가 먼저다. */
    FAILED,
    /** 그 시군구의 성공한 수집 원장이 없다(배치 원장 도입 전 적재분만 있는 경우 포함). */
    NOT_COLLECTED,
    /** 수집 대상 기간 중 한 번도 성공하지 못한 계약월이 있다. */
    PARTIAL,
    /** 마지막 성공 수집이 오래됐다(정기 수집이 멈춘 것으로 본다). */
    STALE,
    /**
     * 수집 대상 기간 전체가 최근에 성공했다. 이때 거래가 없으면 그 기간에 이 단지로 매칭된 거래가 없는 것이다(매칭하지 못한
     * 거래는 {@code pendingGapCount}에 있을 수 있다).
     */
    UP_TO_DATE
}
