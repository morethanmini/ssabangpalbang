package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;

import java.util.Map;
import java.util.Objects;

/**
 * Processor 결과. 거래 1건은 저장 대상({@link Upsert}), 결손({@link Gap}), 제외({@link Excluded}) 중 하나다(항목을 거르지 않는다).
 *
 * <p>{@code source}는 Reader가 받은 원문(쌍둥이로 바뀌기 전, S15P31F104-207)이다. Writer가 같은 Chunk 트랜잭션에서
 * {@code transaction_source_record}에 보관한다. 재처리(161)·테스트처럼 원문이 없으면 null이다.
 */
public sealed interface TransactionSyncItem permits TransactionSyncItem.Upsert, TransactionSyncItem.Gap,
        TransactionSyncItem.Excluded {

    TransactionSourceRecord source();

    record Upsert(TransactionRow row, String dedupKey, TransactionSourceRecord source) implements TransactionSyncItem {

        public Upsert {
            Objects.requireNonNull(row, "row");
            Objects.requireNonNull(dedupKey, "dedupKey");
        }

        public Upsert(TransactionRow row, String dedupKey) {
            this(row, dedupKey, null);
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
            Map<String, String> payload,
            TransactionSourceRecord source
    ) implements TransactionSyncItem {

        public Gap {
            Objects.requireNonNull(gapKey, "gapKey");
            Objects.requireNonNull(reason, "reason");
            payload = Map.copyOf(payload);
        }

        public Gap(String gapKey, GapReasonCode reason, String detail, String matcherVersion, Map<String, String> payload) {
            this(gapKey, reason, detail, matcherVersion, payload, null);
        }

        /**
         * 단지 매칭에 실패한 결손이면 true: {@code APARTMENT_NOT_FOUND}, {@code AMBIGUOUS_MATCH}, {@code REVIEW_REQUIRED}(226 부분일치
         * 보류), 매처의 {@code INVALID_FIELD}
         * (sggCd·umdCd 형식 오류, gap_key = dedup_key). 같은 dedup_key로 이미 저장된 거래는 단지에서 떼어낸다(D2).
         * 정규화 단계 결손({@code RAW:} 키 {@code INVALID_FIELD}, {@code PARSE_ERROR})은 false다.
         */
        public boolean matchingFailure() {
            return switch (reason) {
                case APARTMENT_NOT_FOUND, AMBIGUOUS_MATCH, REVIEW_REQUIRED -> true;
                case INVALID_FIELD -> !gapKey.startsWith(RawGapKey.PREFIX);
                case PARSE_ERROR -> false;
            };
        }
    }

    /**
     * 살아 있는 제외 규칙(S15P31F104-207)에 걸려 매칭하지 않은 거래. 저장하지도 결손을 만들지도 않고 원장 {@code excluded_count}로만
     * 센다. 원문은 보관한다.
     *
     * @param gapKey          거래의 dedup_key 또는 {@code RAW:} 키
     * @param exclusionRuleId 걸린 규칙 id
     */
    record Excluded(String gapKey, long exclusionRuleId, TransactionSourceRecord source) implements TransactionSyncItem {

        public Excluded {
            Objects.requireNonNull(gapKey, "gapKey");
        }
    }
}
