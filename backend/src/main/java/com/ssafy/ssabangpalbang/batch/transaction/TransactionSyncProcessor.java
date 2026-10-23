package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult;
import com.ssafy.ssabangpalbang.batch.matching.TradeMatchInput;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Invalid;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Normalized;
import org.springframework.batch.item.ItemProcessor;

import java.util.Objects;

/**
 * 거래 1건: 정규화 → {@link TradeMatchInput} → 159 매처 → 저장 대상 또는 결손. 항목을 거르지 않는다(null 반환 없음).
 *
 * <p>매처는 Job 실행마다 만든 스냅샷만 읽으므로 거래마다 DB를 조회하지 않는다. 매칭 실패 거래로
 * {@code apartment} 행을 만들지 않는다.
 */
public class TransactionSyncProcessor implements ItemProcessor<AptTradeItem, TransactionSyncItem> {

    private final ApartmentMatcher matcher;

    public TransactionSyncProcessor(ApartmentMatcher matcher) {
        this.matcher = Objects.requireNonNull(matcher, "matcher");
    }

    @Override
    public TransactionSyncItem process(AptTradeItem item) {
        TradeNormalizer.Result normalized = TradeNormalizer.normalize(item);
        if (normalized instanceof Invalid invalid) {
            return new TransactionSyncItem.Gap(
                    invalid.gapKey(), invalid.reason(), invalid.detail(), null, TradeNormalizer.payload(item)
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
                    trade.dedupKey()
            );
        }
        MatchResult.Unmatched unmatched = (MatchResult.Unmatched) result;
        return new TransactionSyncItem.Gap(
                trade.dedupKey(),
                unmatched.reasonCode(),
                unmatched.detail(),
                unmatched.matcherVersion(),
                TradeNormalizer.payload(item)
        );
    }
}
