package com.ssafy.ssabangpalbang.fieldvisit.domain;

/**
 * 체크리스트 항목의 출처다(AI-014 AC2, 정책 P11-D4). 원문/AI 구분용이며 기록이 없으면 null(알 수 없음)이다.
 */
public enum ChecklistItemSource {
    /** AI가 단지 특성에 맞춰 고른 항목. */
    AI_SELECTED,
    /** AI 결과를 쓰지 않고 기본 양식(카탈로그·고정)으로 만든 항목. */
    DEFAULT_TEMPLATE,
    /** 참여자가 전체 목록에서 직접 추가한 항목. */
    USER_ADDED
}
