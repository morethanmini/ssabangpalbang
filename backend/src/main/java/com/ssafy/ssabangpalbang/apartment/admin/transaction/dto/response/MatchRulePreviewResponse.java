package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import java.util.List;

/**
 * 수동 매칭 규칙 미리보기(S15P31F104-207). 적용 API는 같은 계산을 서버에서 다시 한다.
 *
 * @param pendingGapsCovered           이 규칙으로 다시 매칭될 PENDING 결손 수
 * @param pendingGapsNotCovered        같은 aptSeq지만 덮이지 않는 PENDING 결손 수(다른 동, 동 정보 없음, 필드 오류, 제외 규칙 범위,
 *                                     다른 동 규칙이 우선하는 동)
 * @param existingTransactionsAffected 이 aptSeq(+동)으로 이미 저장된 거래 중 대상 아파트가 아닌 것의 수(단지 전체 규칙이면 살아 있는 동
 *                                     규칙이 따로 있는 동은 뺀다)
 * @param representable                적용 가능 여부
 * @param blockReason                  적용할 수 없으면 사유, 가능하면 null
 * @param splitComplexWarning          이 aptSeq의 후보가 둘 이상이거나 저장 거래가 둘 이상의 아파트에 걸쳐 있음(먼저 238 병합 권장, 적용은 막지 않음)
 * @param candidateApartmentIds        결손 후보 id와 저장 거래 아파트 id의 합집합(오름차순)
 * @param activeRule                   같은 aptSeq·동의 살아 있는 규칙(없으면 null). 다른 아파트면 적용은 409 MATCH_RULE_CONFLICT
 * @param ingestRunning                적재 Job 실행 중이라 지금 적용하면 409(잠금 없이 본 값, 안내용)
 */
public record MatchRulePreviewResponse(
        int pendingGapsCovered,
        int pendingGapsNotCovered,
        int existingTransactionsAffected,
        boolean representable,
        MatchRuleBlockReason blockReason,
        boolean splitComplexWarning,
        List<Long> candidateApartmentIds,
        ActiveRule activeRule,
        boolean ingestRunning
) {

    public record ActiveRule(long ruleId, long apartmentId) {
    }
}
