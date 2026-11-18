package com.ssafy.ssabangpalbang.fieldvisit.domain;

/**
 * 음성 분배로 만든 기록이 가리키는 출처 STT 문장 범위(FE-007).
 *
 * @param seq       받아쓰기 구간 순서. 구간이 없는 기록은 전체 문장을 나눈 조각 순서
 * @param charStart 그 구간 문장 안 시작 위치(포함, 코드 포인트)
 * @param charEnd   끝 위치(제외)
 * @param startMs   출처 구간의 실제 시작 시각. 구간이 없으면 null
 * @param endMs     출처 구간의 실제 끝 시각
 */
public record VoiceSourceSpan(int seq, int charStart, int charEnd, Integer startMs, Integer endMs) {
}
