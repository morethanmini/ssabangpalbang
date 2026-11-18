package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;

import java.util.Objects;

/**
 * Reader가 내보내는 거래 1건(S15P31F104-207).
 *
 * @param original API 응답 원문 그대로(원문 보관용)
 * @param item     처리할 거래. 쌍둥이 거래면 Partition 전체에서 정한 남는 1건이고({@link TradeDuplicateResolver}),
 *                 아니면 {@code original}과 같다
 */
public record TradeReadItem(AptTradeItem original, AptTradeItem item) {

    public TradeReadItem {
        Objects.requireNonNull(original, "original");
        Objects.requireNonNull(item, "item");
    }

    public static TradeReadItem of(AptTradeItem item) {
        return new TradeReadItem(item, item);
    }
}
