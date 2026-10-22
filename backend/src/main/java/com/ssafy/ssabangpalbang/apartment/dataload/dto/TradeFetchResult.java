package com.ssafy.ssabangpalbang.apartment.dataload.dto;

import java.util.List;
import java.util.Objects;

/**
 * 실거래 API 한 지역·월 조회 결과. {@code items.size() == totalCount}가 보장된다(다르면 클라이언트가 예외를 던진다).
 *
 * @param pageCount 호출한 페이지 수. 결과가 없어도 첫 페이지를 호출했으므로 1이다
 */
public record TradeFetchResult(List<AptTradeItem> items, int totalCount, int pageCount) {

    public TradeFetchResult {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }
}
