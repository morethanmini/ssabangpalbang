package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

/**
 * 재연결 이력 1건(S15P31F104-226). 시각은 Asia/Seoul 오프셋이다.
 *
 * @param scope     범위 JSON(aptSeq, aptDong, fromYm, toYm 또는 matchMethod)
 * @param target    목표 JSON(type, apartmentId, ruleId)
 * @param lastError 마지막 실패의 예외 종류·SQLState(메시지 원문 없음)
 */
public record RelinkHistoryItem(
        long historyId,
        String operation,
        String aptSeq,
        String aptDong,
        JsonNode scope,
        JsonNode target,
        String reason,
        String status,
        RelinkCounts counts,
        Long ruleId,
        boolean ruleChanged,
        boolean transactionsDone,
        boolean recoveryDone,
        int attemptCount,
        String requestedBy,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String lastError
) {
}
