package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

/**
 * 결손 제외 규칙 해제 결과(S15P31F104-207).
 *
 * @param status              {@code DELETED} 또는 {@code ALREADY_DELETED}(아무것도 바꾸지 않음)
 * @param reopenedGaps        이 규칙으로 IGNORED였다가 PENDING으로 되돌린 결손 수
 * @param recreatedFromSource 범위 안 원문으로 새로 만든 PENDING 결손 수(2026-10-26 결정 D3: 규칙이 살아 있는 동안 처음 들어와 결손 없이
 *                            제외로만 세어진 거래. 이미 저장·PENDING이거나 다른 제외 규칙에 걸리는 키는 빼고 gap_key별 최신 원문 1건)
 * @param reprocess           되돌린 결손과 다시 만든 결손의 즉시 재처리 결과({@code ALREADY_DELETED}·대상 결손 없음이면 {@code NOT_RUN})
 */
public record ExclusionDeleteResponse(
        long exclusionId,
        String status,
        int reopenedGaps,
        int recreatedFromSource,
        ReprocessSummary reprocess
) {
}
