package com.ssafy.ssabangpalbang.aiexecution;

/**
 * 사용자에게 보여 줄 AI 생성 표시 상태(AI-014 1단계). 실행 기록이 보장하는 사실만 상태로 만든다.
 * 「일부 기본 항목 적용」은 현재 기록에 구분할 필드가 없어 이 단계에 없다(계약 DRAFT의 미정 항목).
 */
public enum AiGenerationDisplayState {
    /** AI 결과를 그대로 채택해 제공(성공 배지는 품질·사실 보증이 아니다). */
    AI_GENERATED,
    /** AI 호출 여부와 무관하게 기본 양식(카탈로그·하드코딩·결정적 규칙)으로 제공. */
    DEFAULT_FORM,
    /** 이미 만들어진 결과를 재사용. 원래 AI 결과였는지는 이 기록만으로 알 수 없다. */
    REUSED,
    /** 생성에 실패했다. 재시도 노출 조건은 팀 합의 전이라 상태에 넣지 않는다. */
    FAILED,
    /** 아직 생성 중(표시 상태가 아니라 진행 상태). */
    IN_PROGRESS,
    /** 이력을 확인할 수 없다(기록 없음·오래 열려 결과 unknown·모순된 기록). */
    UNKNOWN
}
