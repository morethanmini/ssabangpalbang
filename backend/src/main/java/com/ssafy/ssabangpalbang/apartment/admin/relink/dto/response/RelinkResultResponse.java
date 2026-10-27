package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

/**
 * 재연결 실행·재시도 결과(S15P31F104-226). {@code status}가 {@code PARTIAL}·{@code FAILED}면 성공이 아니다(재시도 API로 이어서 맞춘다).
 *
 * @param ruleId 적용·수정으로 만든 규칙 또는 해제한 규칙 id(규칙을 바꾸지 않는 작업이면 null)
 */
public record RelinkResultResponse(long historyId, String operation, String status, RelinkCounts counts, Long ruleId) {
}
