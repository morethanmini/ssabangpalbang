package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.batch.ledger.TransactionPartitionLedgerListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.retry.support.RetryTemplate;

import java.util.Iterator;
import java.util.Objects;

/**
 * Partition(lawd_code × deal_ym 1개)의 거래를 {@link #open}에서 모든 페이지 조회해 차례로 내보낸다.
 *
 * <p>페이지를 다 읽은 뒤 건수를 검증해야 "일부만 읽고 DONE"을 막을 수 있어 메모리에 모두 올린다(서울 구·월당
 * 수백~2천 건). 외부 API 일시 장애는 조회 단위로 재시도하고, 장애를 빈 결과로 바꾸지 않는다(예외가 Step을 실패시킨다).
 * 상태를 저장하지 않는다(saveState=false). 실패한 Partition은 처음부터 다시 처리하며 Writer UPSERT가 멱등이다.
 *
 * <p>같은 {@code dedup_key}로 정규화되는 거래는 {@link TradeDuplicateResolver}가 Partition 전체를 보고 정한 1건으로
 * 바꿔 내보낸다(항목 수는 그대로). 응답 순서·Chunk 경계와 무관하게 같은 값이 저장된다.
 */
public class TradeItemReader implements ItemStreamReader<AptTradeItem> {

    private static final Logger log = LoggerFactory.getLogger(TradeItemReader.class);
    // 스펙 가정(구·월당 수천 건)을 넘는 규모면 메모리 적재 방식을 다시 검토해야 하므로 경고만 남긴다.
    private static final int LARGE_PARTITION_WARN_THRESHOLD = 10_000;

    private final AptTradeClient tradeClient;
    private final RetryTemplate retryTemplate;
    private final String lawdCode;
    private final String dealYm;
    private Iterator<AptTradeItem> iterator;

    public TradeItemReader(AptTradeClient tradeClient, RetryTemplate retryTemplate, String lawdCode, String dealYm) {
        this.tradeClient = Objects.requireNonNull(tradeClient);
        this.retryTemplate = Objects.requireNonNull(retryTemplate);
        this.lawdCode = Objects.requireNonNull(lawdCode, "lawdCode");
        this.dealYm = Objects.requireNonNull(dealYm, "dealYm");
    }

    @Override
    public void open(ExecutionContext executionContext) {
        TradeFetchResult result = retryTemplate.execute(context -> tradeClient.fetch(lawdCode, dealYm));
        executionContext.putInt(TransactionPartitionLedgerListener.PAGE_COUNT_KEY, result.pageCount());
        if (result.totalCount() > LARGE_PARTITION_WARN_THRESHOLD) {
            log.warn("[batch] 실거래 Partition 규모가 큽니다 · lawdCode={} · dealYm={} · {}건",
                    lawdCode, dealYm, result.totalCount());
        }
        // 쌍둥이 거래(같은 dedup_key)는 Partition 전체에서 응답 순서와 무관한 1건으로 정한다(Chunk 경계 포함).
        iterator = TradeDuplicateResolver.resolve(result.items()).iterator();
    }

    @Override
    public AptTradeItem read() {
        if (iterator == null || !iterator.hasNext()) {
            return null;
        }
        return iterator.next();
    }

    @Override
    public void update(ExecutionContext executionContext) {
        // saveState=false: 재시작 위치를 남기지 않는다.
    }

    @Override
    public void close() {
        iterator = null;
    }
}
