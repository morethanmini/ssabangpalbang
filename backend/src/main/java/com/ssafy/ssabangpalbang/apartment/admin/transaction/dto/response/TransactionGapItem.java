package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * PENDING 실거래 결손 1건(S15P31F104-207).
 *
 * @param triedKeys             매처가 시도한 키({@code reason_detail}의 {@code keys=[..]}, 없으면 빈 목록)
 * @param candidateApartmentIds 매처가 확정하지 못한 후보 아파트 id(AMBIGUOUS_MATCH, REVIEW_REQUIRED)
 * @param candidateWarnings     후보 아파트마다 이 결손 원문(payload)과 비교한 경고(D5, {@code candidateApartmentIds} 순서)
 * @param payload               결손 payload(API 원문 필드)
 * @param sourceRecordIds       이 결손 키({@code gap_key})의 원문 id({@code transaction_source_record.id}). 207 배포 전 결손은 비어 있다
 */
public record TransactionGapItem(
        long id,
        String gapKey,
        String reasonCode,
        String reasonDetail,
        List<String> triedKeys,
        List<Long> candidateApartmentIds,
        List<CandidateWarning> candidateWarnings,
        String matcherVersion,
        int retryCount,
        JsonNode payload,
        List<Long> sourceRecordIds,
        OffsetDateTime createdAt,
        OffsetDateTime lastSeenAt,
        OffsetDateTime lastRetriedAt
) {
}
