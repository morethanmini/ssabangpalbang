package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import java.util.List;

/**
 * @param sourceRecordId  출처 STT 기록 id. 원래 STT 기록은 그대로 남는다
 * @param createdCount    이번 요청으로 새로 만든 기록 수
 * @param alreadyAppliedCount 같은 clientRequestId로 이미 만들어져 있던 기록 수
 * @param records         요청 순서대로의 결과
 */
public record VoiceDistributionApplyResponse(
        Long sourceRecordId,
        int createdCount,
        int alreadyAppliedCount,
        List<AppliedRecord> records
) {

    /**
     * @param created false면 이전 요청에서 이미 만들어진 기록이다
     */
    public record AppliedRecord(
            String clientRequestId,
            Long recordId,
            Long checklistItemId,
            boolean created
    ) {
    }
}
