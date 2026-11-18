package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static com.ssafy.ssabangpalbang.batch.transaction.TradeItemFixture.trade;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 정규화 → 159 매처 → 저장 대상/결손 분류. 스냅샷은 메모리에서 만든다(DB 불필요).
 */
class TransactionSyncProcessorTest {

    private static final long ROAD_APARTMENT = 10L;
    private static final long RULE_APARTMENT = 20L;
    private static final long TWIN_A = 30L;
    private static final long TWIN_B = 31L;

    private final TransactionSyncProcessor processor = new TransactionSyncProcessor(new ApartmentMatcher(
            ApartmentMatchSnapshot.of(
                    List.of(
                            apartment(ROAD_APARTMENT, "백육십테스트", "서울특별시 강남구 백육십로 160"),
                            apartment(RULE_APARTMENT, "수동등록단지", "서울특별시 강남구 다른로 1"),
                            apartment(TWIN_A, "쌍둥이가", "서울특별시 강남구 쌍둥이로 7"),
                            apartment(TWIN_B, "쌍둥이나", "서울특별시 강남구 쌍둥이로 7")
                    ),
                    List.of(new MatchRuleRow("11680-RULE", "", RULE_APARTMENT))
            )
    ));

    @Test
    void 도로명으로_매칭되면_저장_대상이고_매칭_방식과_버전을_담는다() {
        TransactionSyncItem item = processor.process(trade().canceled("O", "26.09.20").build());

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.dedupKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
            TransactionRow row = upsert.row();
            assertThat(row.apartmentId()).isEqualTo(ROAD_APARTMENT);
            assertThat(row.matchMethod()).isEqualTo(MatchMethod.ROAD_ADDRESS);
            assertThat(row.matcherVersion()).isEqualTo(ApartmentMatcher.MATCHER_VERSION);
            assertThat(row.price()).isEqualTo(285_000L);
            assertThat(row.exclusiveArea()).isEqualByComparingTo("84.96");
            assertThat(row.floor()).isEqualTo(12);
            assertThat(row.canceled()).isTrue();
            assertThat(row.canceledDate()).isEqualTo(LocalDate.of(2026, 9, 20));
            assertThat(row.aptSeq()).isEqualTo("11680-9160");
            assertThat(row.aptDong()).isEqualTo("101");
        });
    }

    @Test
    void 수동_규칙이_있으면_MANUAL_RULE로_저장한다() {
        TransactionSyncItem item = processor.process(trade().aptSeq("11680-RULE").road("없는로", "00001").build());

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.row().apartmentId()).isEqualTo(RULE_APARTMENT);
            assertThat(upsert.row().matchMethod()).isEqualTo(MatchMethod.MANUAL_RULE);
        });
    }

    @Test
    void 미매칭은_APARTMENT_NOT_FOUND_결손이고_gap_key는_dedup_key다() {
        TransactionSyncItem item = processor.process(
                trade().aptSeq("11680-NONE").aptName("미등록단지").road("없는로", "00001").build()
        );

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
            assertThat(gap.gapKey()).isEqualTo("11680-NONE|2026-09-15|84.96|12|101");
            assertThat(gap.matcherVersion()).isEqualTo(ApartmentMatcher.MATCHER_VERSION);
            assertThat(gap.detail()).contains("road=");
            assertThat(gap.payload()).containsEntry("aptNm", "미등록단지")
                    .containsEntry("aptSeq", "11680-NONE")
                    .containsEntry("dealAmount", "285,000")
                    .doesNotContainKey("serviceKey");
        });
    }

    @Test
    void 후보를_확정하지_못하면_AMBIGUOUS_MATCH_결손이다() {
        TransactionSyncItem item = processor.process(
                trade().aptName("모르는이름").road("쌍둥이로", "00007").build()
        );

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Gap.class, gap ->
                assertThat(gap.reason()).isEqualTo(GapReasonCode.AMBIGUOUS_MATCH));
    }

    @Test
    void 매처의_필드_검증_실패는_INVALID_FIELD이고_gap_key는_dedup_key다() {
        TransactionSyncItem item = processor.process(trade().legalDongCode(null).build());

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(GapReasonCode.INVALID_FIELD);
            assertThat(gap.gapKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
            assertThat(gap.matcherVersion()).isEqualTo(ApartmentMatcher.MATCHER_VERSION);
        });
    }

    @Test
    void 키_필수값이_없으면_매처를_거치지_않고_RAW_키_INVALID_FIELD다() {
        TransactionSyncItem item = processor.process(trade().aptSeq(null).build());

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(GapReasonCode.INVALID_FIELD);
            assertThat(gap.gapKey()).startsWith("RAW:");
            assertThat(gap.matcherVersion()).isNull();
        });
    }

    @Test
    void 가격_파싱_실패는_매칭되는_단지여도_PARSE_ERROR_결손이다() {
        TransactionSyncItem item = processor.process(trade().dealAmount("abc").build());

        assertThat(item).isInstanceOfSatisfying(TransactionSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(GapReasonCode.PARSE_ERROR);
            assertThat(gap.gapKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
            assertThat(gap.matcherVersion()).isNull();
        });
    }

    private static ApartmentRow apartment(long id, String name, String address) {
        return new ApartmentRow(id, name, address, "역삼동", "1168010100", "11680");
    }
}
