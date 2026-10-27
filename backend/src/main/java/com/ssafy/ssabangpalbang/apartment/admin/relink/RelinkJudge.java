package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.LatestSource;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.ScopeTransaction;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.TradePayloadReader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult;
import com.ssafy.ssabangpalbang.batch.matching.TradeMatchInput;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncProcessor;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 저장 거래 1건을 현재(또는 미리보기용) 스냅샷으로 다시 판정한다(S15P31F104-226). 미리보기와 실행이 같은 코드를 쓴다.
 *
 * <ol>
 *   <li>수동 규칙: 거래의 {@code apt_seq}·{@code apt_dong}만으로 판정한다(원문 불필요). 살아 있는 동 규칙 → 단지 전체 규칙.</li>
 *   <li>규칙이 없으면 자동 매칭 단계가 필요하다. 원문(207 {@code transaction_source_record})으로 160과 같은 매처를 돌린다.
 *       매칭되면 {@link Link}, 실패하면 {@link Detach}(사유·후보는 160 Processor와 같은 형식).</li>
 *   <li>원문이 없거나 읽을 수 없으면 {@link NoSource}(바꾸지 않는다). 단 {@code detachWithoutSource}이면(배포 시
 *       {@code NAME_PARTIAL} 전환, 규칙 해제로 규칙을 잃는 거래 미리보기) 저장 행 값으로 만든 payload로 떼어낸다.</li>
 * </ol>
 */
final class RelinkJudge {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private RelinkJudge() {
    }

    /**
     * @param source               그 거래의 최근 원문(없으면 null)
     * @param detachWithoutSource  원문이 없을 때 떼어낼지. 떼어내면 사유는 {@code noSourceReason}
     * @param noSourceReason       원문 없이 떼어낼 때의 결손 사유
     * @param noSourceDetail       원문 없이 떼어낼 때의 결손 상세(후보 id 접두는 이 메서드가 붙인다)
     */
    static Judgement judge(
            ScopeTransaction transaction,
            ApartmentMatcher matcher,
            LatestSource source,
            boolean detachWithoutSource,
            GapReasonCode noSourceReason,
            String noSourceDetail
    ) {
        MatchResult.Matched byRule = matcher.matchByRule(transaction.aptSeq(), transaction.aptDong());
        if (byRule != null) {
            return new Link(byRule.apartmentId(), byRule.method(), byRule.matcherVersion());
        }
        AptTradeItem item = source == null ? null : readOrNull(source.payloadJson());
        if (item == null) {
            if (!detachWithoutSource) {
                return NoSource.INSTANCE;
            }
            String detail = noSourceReason == GapReasonCode.REVIEW_REQUIRED
                    ? ApartmentGapReason.CANDIDATE_IDS_PREFIX + transaction.apartmentId() + " " + noSourceDetail
                    : noSourceDetail;
            return new Detach(
                    noSourceReason,
                    truncate(detail),
                    ApartmentMatcher.MATCHER_VERSION,
                    toJson(ApartmentMatchRuleDeletionService.payload(transaction.toAttached()))
            );
        }
        MatchResult result = matcher.match(new TradeMatchInput(
                item.sigunguCode(),
                item.legalDongCode(),
                item.legalDongName(),
                item.aptName(),
                item.aptSeq(),
                item.aptDong(),
                item.roadName(),
                item.roadMainNumber(),
                item.roadSubNumber()
        ));
        if (result instanceof MatchResult.Matched matched) {
            return new Link(matched.apartmentId(), matched.method(), matched.matcherVersion());
        }
        MatchResult.Unmatched unmatched = (MatchResult.Unmatched) result;
        return new Detach(
                unmatched.reasonCode(),
                TransactionSyncProcessor.detail(unmatched),
                unmatched.matcherVersion(),
                toJson(TradeNormalizer.payload(item))
        );
    }

    private static AptTradeItem readOrNull(String payloadJson) {
        try {
            return TradePayloadReader.read(payloadJson);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String toJson(Map<String, String> payload) {
        try {
            return OBJECT_MAPPER.writeValueAsString(new TreeMap<>(payload));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("결손 payload를 JSON으로 바꾸지 못했습니다.", exception);
        }
    }

    private static String truncate(String detail) {
        int max = MatchResult.Unmatched.MAX_DETAIL_LENGTH;
        return detail == null || detail.length() <= max ? detail : detail.substring(0, max);
    }

    /** 판정 결과. */
    sealed interface Judgement permits Link, Detach, NoSource {
    }

    /** 이 아파트에 연결한다. */
    record Link(long apartmentId, MatchMethod method, String matcherVersion) implements Judgement {

        Link {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(matcherVersion, "matcherVersion");
        }
    }

    /** 행을 삭제하고 PENDING 결손({@code gap_key} = dedup_key)으로 남긴다. */
    record Detach(GapReasonCode reason, String detail, String matcherVersion, String payloadJson) implements Judgement {

        Detach {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(payloadJson, "payloadJson");
        }
    }

    /** 원문이 없어 판정하지 못했다(바꾸지 않는다). */
    static final class NoSource implements Judgement {

        static final NoSource INSTANCE = new NoSource();

        private NoSource() {
        }
    }
}
