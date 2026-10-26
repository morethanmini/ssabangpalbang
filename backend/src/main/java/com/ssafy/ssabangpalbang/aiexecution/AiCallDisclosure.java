package com.ssafy.ssabangpalbang.aiexecution;

/**
 * AI 호출 여부 공개(상태와 별도 축). AI를 호출한 뒤 결과를 쓰지 않은 경우에도 호출비가 발생할 수 있으므로
 * 「AI 결과 미사용」을 「AI 미호출/무료」로 표시하지 않는다. 기록이 없으면 UNKNOWN이다.
 */
public enum AiCallDisclosure {
    CALLED,
    NOT_CALLED,
    UNKNOWN
}
