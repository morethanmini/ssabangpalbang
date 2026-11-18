package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.batch.ledger.TransactionPartitionLedgerListener;
import org.junit.jupiter.api.Test;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.retry.support.RetryTemplate;

import java.util.ArrayList;
import java.util.List;

import static com.ssafy.ssabangpalbang.batch.transaction.TradeItemFixture.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Reader가 Partition 전체를 보고 쌍둥이 거래(같은 dedup_key)를 응답 순서와 무관한 1건으로 바꿔 내보내는지 확인한다.
 * 실거래 API 클라이언트는 mock이고 값은 모두 가짜다.
 */
class TradeItemReaderTest {

    private static final String LAWD_CODE = "11680";
    private static final String DEAL_YM = "202609";

    private final AptTradeClient tradeClient = mock(AptTradeClient.class);

    @Test
    void 쌍둥이가_없으면_응답_항목과_순서를_그대로_내보내고_page_count를_남긴다() {
        List<AptTradeItem> items = List.of(
                trade().floor("3").build(),
                trade().floor("1").build(),
                trade().aptSeq(null).build()
        );
        ExecutionContext context = new ExecutionContext();

        List<AptTradeItem> read = readAll(items, 2, context);

        assertThat(read).containsExactlyElementsOf(items);
        assertThat(context.getInt(TransactionPartitionLedgerListener.PAGE_COUNT_KEY)).isEqualTo(2);
    }

    @Test
    void 쌍둥이는_응답_순서와_무관하게_가격이_큰_거래로_모두_바뀌고_항목_수는_그대로다() {
        AptTradeItem high = trade().dealAmount("285,000").build();
        AptTradeItem low = trade().dealAmount("280,000").area("84.9588").build();
        AptTradeItem other = trade().floor("3").build();

        List<AptTradeItem> forward = readAll(List.of(high, other, low));
        List<AptTradeItem> reversed = readAll(List.of(low, other, high));

        assertThat(forward).containsExactly(high, other, high);
        assertThat(reversed).containsExactly(high, other, high);
    }

    @Test
    void 해제되지_않은_거래가_해제_거래보다_뒤라서_남는다() {
        AptTradeItem canceled = trade().dealAmount("300,000").canceled("O", "26.09.20").build();
        AptTradeItem valid = trade().dealAmount("280,000").build();

        assertThat(readAll(List.of(valid, canceled))).containsExactly(valid, valid);
        assertThat(readAll(List.of(canceled, valid))).containsExactly(valid, valid);
    }

    @Test
    void 둘_다_해제면_가격이_큰_거래가_남는다() {
        AptTradeItem high = trade().dealAmount("300,000").canceled("O", "26.09.20").build();
        AptTradeItem low = trade().dealAmount("280,000").canceled("O", "26.09.21").build();

        assertThat(readAll(List.of(high, low))).containsExactly(high, high);
        assertThat(readAll(List.of(low, high))).containsExactly(high, high);
    }

    @Test
    void 가격과_해제가_같으면_원문_필드_순서로_정해_응답_순서와_무관하다() {
        AptTradeItem a = trade().aptName("가단지").build();
        AptTradeItem b = trade().aptName("나단지").build();

        List<AptTradeItem> forward = readAll(List.of(a, b));
        List<AptTradeItem> reversed = readAll(List.of(b, a));

        assertThat(forward).containsExactly(b, b);
        assertThat(reversed).containsExactly(b, b);
    }

    @Test
    void 정상_거래와_dedup_key가_같은_PARSE_ERROR_항목은_쌍둥이로_보고_남는_거래로_바꾼다() {
        // 2026-10-21(164-A): 결손으로 두면 같은 키가 저장과 PENDING 결손에 동시에 남는다(불변식 5).
        AptTradeItem valid = trade().dealAmount("280,000").build();
        AptTradeItem parseError = trade().dealAmount("abc").build();
        AptTradeItem rawKey = trade().dealDay(null).build();

        assertThat(readAll(List.of(parseError, valid, rawKey))).containsExactly(valid, valid, rawKey);
        assertThat(readAll(List.of(valid, rawKey, parseError))).containsExactly(valid, rawKey, valid);
    }

    @Test
    void 같은_키의_정상_거래가_없는_PARSE_ERROR와_RAW_키_항목은_바꾸지_않는다() {
        AptTradeItem valid = trade().dealAmount("280,000").build();
        AptTradeItem lonelyParseError = trade().floor("2").dealAmount("abc").build();
        AptTradeItem floorParseError = trade().floor("층").build();
        AptTradeItem rawKey = trade().dealDay(null).build();

        assertThat(readAll(List.of(lonelyParseError, valid, floorParseError, rawKey)))
                .containsExactly(lonelyParseError, valid, floorParseError, rawKey);
    }

    private List<AptTradeItem> readAll(List<AptTradeItem> items) {
        return readAll(items, 1, new ExecutionContext());
    }

    @Test
    void 쌍둥이로_바뀐_자리에도_바뀌기_전_원문을_함께_내보낸다() {
        // S15P31F104-207: 원문 보관은 쌍둥이로 합쳐지기 전 원문 두 건을 모두 남긴다.
        AptTradeItem high = trade().dealAmount("285,000").build();
        AptTradeItem low = trade().dealAmount("280,000").area("84.9588").build();

        List<TradeReadItem> read = readAllWithOriginals(List.of(low, high), 1, new ExecutionContext());

        assertThat(read).extracting(TradeReadItem::item).containsExactly(high, high);
        assertThat(read).extracting(TradeReadItem::original).containsExactly(low, high);
    }

    private List<AptTradeItem> readAll(List<AptTradeItem> items, int pageCount, ExecutionContext context) {
        return readAllWithOriginals(items, pageCount, context).stream().map(TradeReadItem::item).toList();
    }

    private List<TradeReadItem> readAllWithOriginals(List<AptTradeItem> items, int pageCount, ExecutionContext context) {
        when(tradeClient.fetch(LAWD_CODE, DEAL_YM)).thenReturn(new TradeFetchResult(items, items.size(), pageCount));
        TradeItemReader reader = new TradeItemReader(tradeClient, new RetryTemplate(), LAWD_CODE, DEAL_YM);
        reader.open(context);
        List<TradeReadItem> read = new ArrayList<>();
        TradeReadItem item;
        while ((item = reader.read()) != null) {
            read.add(item);
        }
        reader.close();
        return read;
    }
}
