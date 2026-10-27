package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult;
import com.ssafy.ssabangpalbang.batch.matching.TradeMatchInput;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Invalid;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Normalized;
import org.springframework.batch.item.ItemProcessor;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 거래 1건: 정규화 → 제외 규칙 판정(S15P31F104-207) → {@link TradeMatchInput} → 159 매처 → 저장 대상·결손·제외.
 * 항목을 거르지 않는다(null 반환 없음).
 *
 * <p>매처·제외 규칙은 Job 실행마다 만든 스냅샷만 읽으므로 거래마다 DB를 조회하지 않는다. 매칭 실패 거래로
 * {@code apartment} 행을 만들지 않는다. 제외 규칙은 매칭보다 먼저 본다(제외 대상이 자동 매칭돼 저장되지 않게).
 *
 * <p>원문 보관: Reader가 준 원문({@link TradeReadItem#original()}, 쌍둥이로 바뀌기 전)으로 {@link TransactionSourceRecord}를 만들어
 * 결과에 붙인다. {@link #process(AptTradeItem)}(재처리·테스트)는 원문을 붙이지 않는다.
 *
 * <p>후보가 여럿이라 확정하지 못한 결손({@code AMBIGUOUS_MATCH})과 부분일치 보류 결손({@code REVIEW_REQUIRED}, 226)은
 * {@code reason_detail} 앞에 후보 id를 {@code candidateApartmentIds=1,2 }로 붙인다(관리자 결손 묶음 조회가 읽는다,
 * 223 {@link ApartmentGapReason} 형식).
 */
public class TransactionSyncProcessor implements ItemProcessor<TradeReadItem, TransactionSyncItem> {

    private static final int MAX_DETAIL_LENGTH = 1_000;

    private final ApartmentMatcher matcher;
    private final IngestExclusionSnapshot exclusions;

    public TransactionSyncProcessor(ApartmentMatcher matcher) {
        this(matcher, IngestExclusionSnapshot.empty());
    }

    public TransactionSyncProcessor(ApartmentMatcher matcher, IngestExclusionSnapshot exclusions) {
        this.matcher = Objects.requireNonNull(matcher, "matcher");
        this.exclusions = Objects.requireNonNull(exclusions, "exclusions");
    }

    @Override
    public TransactionSyncItem process(TradeReadItem read) {
        return process(read.item(), source(read.original()));
    }

    /** 원문 없이 처리한다(161 재처리, 단위 테스트). */
    public TransactionSyncItem process(AptTradeItem item) {
        return process(item, null);
    }

    private TransactionSyncItem process(AptTradeItem item, TransactionSourceRecord source) {
        TradeNormalizer.Result normalized = TradeNormalizer.normalize(item);
        String gapKey = normalized instanceof Normalized trade ? trade.dedupKey() : ((Invalid) normalized).gapKey();
        Long exclusionRuleId = exclusions.match(gapKey, item.aptSeq(), item.aptDong());
        if (exclusionRuleId != null) {
            return new TransactionSyncItem.Excluded(gapKey, exclusionRuleId, source);
        }
        if (normalized instanceof Invalid invalid) {
            return new TransactionSyncItem.Gap(
                    invalid.gapKey(), invalid.reason(), invalid.detail(), null, TradeNormalizer.payload(item), source
            );
        }
        Normalized trade = (Normalized) normalized;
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
            return new TransactionSyncItem.Upsert(
                    trade.toRow(matched.apartmentId(), matched.method(), matched.matcherVersion()),
                    trade.dedupKey(),
                    source
            );
        }
        MatchResult.Unmatched unmatched = (MatchResult.Unmatched) result;
        return new TransactionSyncItem.Gap(
                trade.dedupKey(),
                unmatched.reasonCode(),
                detail(unmatched),
                unmatched.matcherVersion(),
                TradeNormalizer.payload(item),
                source
        );
    }

    /** 후보 id가 있으면 앞에 붙인다(1,000자에서 잘려도 후보 id는 남는다). 226 재연결 엔진도 같은 형식으로 결손을 남긴다. */
    public static String detail(MatchResult.Unmatched unmatched) {
        List<Long> candidates = unmatched.candidateIds();
        if (candidates.isEmpty()) {
            return unmatched.detail();
        }
        String detail = ApartmentGapReason.CANDIDATE_IDS_PREFIX
                + candidates.stream().map(String::valueOf).collect(Collectors.joining(","))
                + (unmatched.detail() == null ? "" : " " + unmatched.detail());
        return detail.length() <= MAX_DETAIL_LENGTH ? detail : detail.substring(0, MAX_DETAIL_LENGTH);
    }

    /** 원문 → 보관 값. 키는 원문 자체로 계산한다(쌍둥이로 바뀐 값이 아니다). */
    static TransactionSourceRecord source(AptTradeItem original) {
        TradeNormalizer.Result normalized = TradeNormalizer.normalize(original);
        if (normalized instanceof Normalized trade) {
            return TransactionSourceRecord.of(TradeNormalizer.payload(original), trade.dedupKey(), trade.dedupKey());
        }
        return TransactionSourceRecord.of(TradeNormalizer.payload(original), null, ((Invalid) normalized).gapKey());
    }
}
