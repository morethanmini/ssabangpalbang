package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;

import java.util.List;
import java.util.Objects;

/**
 * 실거래 1건의 단지 매칭 결과.
 * {@link Matched}는 {@code apartment_transaction.match_method}·{@code matcher_version}으로,
 * {@link Unmatched}는 {@code ingest_gap.reason_code}·{@code reason_detail}·{@code matcher_version}으로 저장한다.
 */
public sealed interface MatchResult permits MatchResult.Matched, MatchResult.Unmatched {

    String matcherVersion();

    record Matched(long apartmentId, MatchMethod method, String matcherVersion) implements MatchResult {

        public Matched {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(matcherVersion, "matcherVersion");
        }
    }

    /**
     * @param detail       검토용 정보(시도한 키 등). {@code reason_detail} 컬럼 길이에 맞춰 1,000자 이내
     * @param candidateIds 확정하지 못한 후보 apartment id(오름차순, 최대 5개). 후보가 없었으면 빈 목록
     */
    record Unmatched(
            GapReasonCode reasonCode,
            String detail,
            List<Long> candidateIds,
            String matcherVersion
    ) implements MatchResult {

        public static final int MAX_DETAIL_LENGTH = 1_000;
        public static final int MAX_CANDIDATES = 5;

        public Unmatched {
            Objects.requireNonNull(reasonCode, "reasonCode");
            Objects.requireNonNull(matcherVersion, "matcherVersion");
            detail = detail == null || detail.length() <= MAX_DETAIL_LENGTH
                    ? detail
                    : detail.substring(0, MAX_DETAIL_LENGTH);
            candidateIds = candidateIds == null
                    ? List.of()
                    : List.copyOf(candidateIds.subList(0, Math.min(candidateIds.size(), MAX_CANDIDATES)));
        }
    }
}
