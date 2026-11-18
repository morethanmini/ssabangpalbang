package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import java.util.List;

/**
 * 실거래 원문 보완 재수집 시작 결과(S15P31F104-207). Job은 비동기로 진행된다. 진행 상황은 원장(runKey)으로 본다.
 *
 * @param jobExecutionId 등록한 실거래 Job 실행 id
 */
public record TransactionRecollectResponse(
        String runKey,
        long jobExecutionId,
        List<String> lawdCodes,
        String fromYm,
        String toYm
) {
}
