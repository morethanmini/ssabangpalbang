package com.ssafy.ssabangpalbang.fieldvisit.domain;

/**
 * BE-076 사진 초안의 AI 항목 추천(AI-005) 처리 상태. 실패·폴백을 성공처럼 보이지 않게 그대로 드러낸다.
 * AI-005 연결 전에는 NOT_RUN이다.
 */
public enum FieldPhotoDraftAnalysisState {
    NOT_RUN,
    RUNNING,
    SUCCEEDED,
    FAILED,
    FALLBACK
}
