package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;

import java.util.Map;
import java.util.Objects;

/**
 * Processor 결과. 거래 1건은 저장 대상({@link Upsert}) 또는 결손({@link Gap}) 중 하나다(항목을 거르지 않는다).
 */
public sealed interface TransactionSyncItem permits TransactionSyncItem.Upsert, TransactionSyncItem.Gap {

    record Upsert(TransactionRow row, String dedupKey) implements TransactionSyncItem {

        public Upsert {
            Objects.requireNonNull(row, "row");
            Objects.requireNonNull(dedupKey, "dedupKey");
        }
    }

    /**
     * @param gapKey         dedup_key, 계산할 수 없으면 {@code RAW:} 키
     * @param detail         {@code reason_detail}(1,000자 이내). 서비스 키를 넣지 않는다
     * @param matcherVersion 매처를 거친 결손만 값이 있다(필드 오류 결손은 null)
     * @param payload        실거래 API 원문 필드(BATCH_INGEST 10절), 값이 있는 필드만
     */
    record Gap(
            String gapKey,
            GapReasonCode reason,
            String detail,
            String matcherVersion,
            Map<String, String> payload
    ) implements TransactionSyncItem {

        public Gap {
            Objects.requireNonNull(gapKey, "gapKey");
            Objects.requireNonNull(reason, "reason");
            payload = Map.copyOf(payload);
        }

        /**
         * 단지 매칭에 실패한 결손이면 true: {@code APARTMENT_NOT_FOUND}, {@code AMBIGUOUS_MATCH}, 매처의 {@code INVALID_FIELD}
         * (sggCd·umdCd 형식 오류, gap_key = dedup_key). 같은 dedup_key로 이미 저장된 거래는 단지에서 떼어낸다(D2).
         * 정규화 단계 결손({@code RAW:} 키 {@code INVALID_FIELD}, {@code PARSE_ERROR})은 false다.
         */
        public boolean matchingFailure() {
            return switch (reason) {
                case APARTMENT_NOT_FOUND, AMBIGUOUS_MATCH -> true;
                case INVALID_FIELD -> !gapKey.startsWith(RawGapKey.PREFIX);
                case PARSE_ERROR -> false;
            };
        }
    }
}
