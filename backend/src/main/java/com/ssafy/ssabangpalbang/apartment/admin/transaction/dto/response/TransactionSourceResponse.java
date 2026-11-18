package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 실거래 원문 조회 결과(S15P31F104-207).
 *
 * @param key               조회한 키(dedupKey 또는 gapKey)
 * @param keyType           {@code DEDUP_KEY} 또는 {@code GAP_KEY}
 * @param sourceAvailable   원문이 1건 이상 있으면 true. 207 배포 전 저장된 거래는 false다(원문이 있는 것처럼 보이지 않게)
 * @param storedTransaction 이 키로 저장된 실거래(없으면 null)
 * @param sources           원문(처음 관측순). 같은 dedup_key로 합쳐진 정정·쌍둥이 원문이 여러 행일 수 있다
 */
public record TransactionSourceResponse(
        String key,
        String keyType,
        boolean sourceAvailable,
        StoredTransaction storedTransaction,
        List<SourceItem> sources
) {

    public record StoredTransaction(long id, long apartmentId, String matchMethod, long price, boolean canceled) {
    }

    public record SourceItem(
            long id,
            String contentHash,
            String dedupKey,
            String gapKey,
            String lawdCode,
            String dealYm,
            JsonNode payload,
            String firstSeenRunKey,
            String lastSeenRunKey,
            OffsetDateTime firstSeenAt,
            OffsetDateTime lastSeenAt,
            int seenCount
    ) {
    }
}
