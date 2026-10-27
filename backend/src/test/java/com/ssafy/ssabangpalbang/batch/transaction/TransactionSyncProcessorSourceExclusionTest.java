package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot.ActiveRule;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionTarget;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ssafy.ssabangpalbang.batch.transaction.TradeItemFixture.trade;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-207 Processor 추가 동작(DB 불필요): 제외 규칙은 매칭보다 먼저, 원문은 쌍둥이로 바뀌기 전 값으로 보관 값을 만든다,
 * 후보 id를 {@code reason_detail} 앞에 붙인다, jibun·buildYear는 RAW 키·dedup_key에 들어가지 않는다. 값은 모두 가짜다.
 */
class TransactionSyncProcessorSourceExclusionTest {

    private static final long ROAD_APARTMENT = 10L;
    private static final long TWIN_A = 30L;
    private static final long TWIN_B = 31L;

    private static ApartmentMatcher matcher() {
        return new ApartmentMatcher(ApartmentMatchSnapshot.of(
                List.of(
                        apartment(ROAD_APARTMENT, "백육십테스트", "서울특별시 강남구 백육십로 160"),
                        apartment(TWIN_A, "쌍둥이가", "서울특별시 강남구 쌍둥이로 7"),
                        apartment(TWIN_B, "쌍둥이나", "서울특별시 강남구 쌍둥이로 7")
                ),
                List.<MatchRuleRow>of()
        ));
    }

    @Test
    void 단지_제외_규칙이_있으면_도로명으로_매칭되는_거래도_매칭하지_않고_Excluded다() {
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher(), IngestExclusionSnapshot.of(List.of(
                new ActiveRule(5L, IngestExclusionTarget.complex("11680-9160", ""))
        )));

        TransactionSyncItem item = processor.process(trade().build());

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Excluded.class, excluded -> {
            assertThat(excluded.exclusionRuleId()).isEqualTo(5L);
            assertThat(excluded.gapKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
            assertThat(excluded.source()).isNull();
        });
    }

    @Test
    void 동_제외_규칙은_그_동만_빼고_거래_키_규칙은_그_키만_뺀다() {
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher(), IngestExclusionSnapshot.of(List.of(
                new ActiveRule(6L, IngestExclusionTarget.complex("11680-9160", "102")),
                new ActiveRule(7L, IngestExclusionTarget.transaction("11680-9160|2026-09-15|84.96|3|101"))
        )));

        assertThat(processor.process(trade().aptDong("102").build()))
                .isInstanceOf(TransactionSyncItem.Excluded.class);
        assertThat(processor.process(trade().floor("3").build()))
                .isInstanceOfSatisfying(TransactionSyncItem.Excluded.class,
                        excluded -> assertThat(excluded.exclusionRuleId()).isEqualTo(7L));
        assertThat(processor.process(trade().build())).isInstanceOf(TransactionSyncItem.Upsert.class);
    }

    @Test
    void 키를_만들_수_없는_거래도_RAW_키_거래_제외_규칙으로_뺄_수_있다() {
        AptTradeItem broken = trade().dealDay(null).build();
        String rawKey = ((TradeNormalizer.Invalid) TradeNormalizer.normalize(broken)).gapKey();
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher(), IngestExclusionSnapshot.of(List.of(
                new ActiveRule(8L, IngestExclusionTarget.transaction(rawKey))
        )));

        assertThat(processor.process(broken)).isInstanceOfSatisfying(TransactionSyncItem.Excluded.class,
                excluded -> assertThat(excluded.gapKey()).startsWith(RawGapKey.PREFIX));
    }

    @Test
    void Reader_원문으로_보관_값을_만들고_처리는_쌍둥이로_바뀐_값으로_한다() {
        AptTradeItem low = trade().dealAmount("280,000").area("84.9588").source("123-4", "2004").build();
        AptTradeItem high = trade().dealAmount("285,000").source("123-4", "2004").build();
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher());

        TransactionSyncItem item = processor.process(new TradeReadItem(low, high));

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.row().price()).isEqualTo(285_000L);
            TransactionSourceRecord source = upsert.source();
            assertThat(source).isNotNull();
            assertThat(source.dedupKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
            assertThat(source.gapKey()).isEqualTo(source.dedupKey());
            assertThat(source.contentHash()).matches("[0-9a-f]{64}");
            assertThat(source.payloadJson())
                    .contains("\"dealAmount\":\"280,000\"", "\"excluUseAr\":\"84.9588\"",
                            "\"jibun\":\"123-4\"", "\"buildYear\":\"2004\"")
                    .doesNotContain("serviceKey");
        });
        TransactionSyncItem twin = processor.process(new TradeReadItem(high, high));
        assertThat(twin.source().contentHash()).isNotEqualTo(item.source().contentHash());
    }

    @Test
    void 같은_내용이면_같은_해시이고_필드_순서와_무관하다() {
        TransactionSourceRecord first = TransactionSyncProcessor.source(trade().source("1", "2000").build());
        TransactionSourceRecord second = TransactionSyncProcessor.source(trade().source("1", "2000").build());

        assertThat(first).isEqualTo(second);
    }

    @Test
    void 숫자_해석에_실패한_원문은_dedup_key가_없고_gap_key만_있다() {
        TransactionSourceRecord source = TransactionSyncProcessor.source(trade().dealAmount("abc").build());

        assertThat(source.dedupKey()).isNull();
        assertThat(source.gapKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
    }

    @Test
    void 지번_건축연도는_RAW_키와_dedup_key에_들어가지_않는다() {
        AptTradeItem without = trade().dealDay(null).build();
        AptTradeItem with = trade().dealDay(null).source("123-4", "2004").build();

        assertThat(((TradeNormalizer.Invalid) TradeNormalizer.normalize(with)).gapKey())
                .isEqualTo(((TradeNormalizer.Invalid) TradeNormalizer.normalize(without)).gapKey());
        assertThat(TradeNormalizer.payload(with)).containsEntry("jibun", "123-4").containsEntry("buildYear", "2004");
        assertThat(TradeNormalizer.payload(without)).doesNotContainKeys("jibun", "buildYear");
        assertThat(((TradeNormalizer.Normalized) TradeNormalizer.normalize(trade().source("9", "1999").build())).dedupKey())
                .isEqualTo("11680-9160|2026-09-15|84.96|12|101");
    }

    @Test
    void 후보를_확정하지_못한_결손은_reason_detail_앞에_후보_id가_붙는다() {
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher());

        TransactionSyncItem item = processor.process(trade().aptName("모르는이름").road("쌍둥이로", "00007").build());

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(GapReasonCode.AMBIGUOUS_MATCH);
            assertThat(gap.detail()).startsWith("candidateApartmentIds=30,31 ").contains("stage=");
            assertThat(ApartmentGapReason.candidateApartmentIds(gap.detail())).containsExactly(TWIN_A, TWIN_B);
        });
    }

    private static ApartmentRow apartment(long id, String name, String address) {
        return new ApartmentRow(id, name, address, "역삼동", "1168010100", "11680");
    }
}
