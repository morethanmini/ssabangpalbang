package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Invalid;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Normalized;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.Map;

import static com.ssafy.ssabangpalbang.batch.transaction.TradeItemFixture.trade;
import static org.assertj.core.api.Assertions.assertThat;

class TradeNormalizerTest {

    @Test
    void 정상_거래는_새_dedup_key와_저장_값을_만든다() {
        Normalized result = normalized(trade().build());

        assertThat(result.dedupKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
        assertThat(result.aptSeq()).isEqualTo("11680-9160");
        assertThat(result.aptDong()).isEqualTo("101");
        assertThat(result.dealDate()).isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(result.exclusiveArea()).isEqualByComparingTo("84.96");
        assertThat(result.exclusiveArea().scale()).isEqualTo(2);
        assertThat(result.price()).isEqualTo(285_000L);
        assertThat(result.floor()).isEqualTo(12);
        assertThat(result.canceled()).isFalse();
        assertThat(result.canceledDate()).isNull();
    }

    @Test
    void 가격은_키에_들어가지_않는다() {
        assertThat(normalized(trade().dealAmount("280,000").build()).dedupKey())
                .isEqualTo(normalized(trade().dealAmount("285,000").build()).dedupKey());
    }

    @Test
    void 면적_표기만_다르면_같은_키다() {
        assertThat(normalized(trade().area("84.9600").build()).dedupKey())
                .isEqualTo(normalized(trade().area("84.96").build()).dedupKey())
                .isEqualTo("11680-9160|2026-09-15|84.96|12|101");
        assertThat(normalized(trade().area("84.9").build()).dedupKey())
                .isEqualTo("11680-9160|2026-09-15|84.90|12|101");
    }

    @Test
    void 반올림하면_같아지는_면적은_같은_키로_합쳐진다_수용한_한계() {
        assertThat(normalized(trade().area("84.9612").build()).dedupKey())
                .isEqualTo(normalized(trade().area("84.9588").build()).dedupKey())
                .contains("|84.96|");
    }

    @ParameterizedTest
    @CsvSource({"84.965,84.97", "84.9649,84.96", "59.995,60.00", "0.004,0.00"})
    void 면적은_소수_2자리_HALF_UP이다(String raw, String expected) {
        Normalized result = normalized(trade().area(raw).build());

        assertThat(result.exclusiveArea().toPlainString()).isEqualTo(expected);
        assertThat(result.dedupKey()).contains("|" + expected + "|");
    }

    @Test
    void 지하층은_음수로_키에_들어간다() {
        Normalized result = normalized(trade().floor("-1").build());

        assertThat(result.floor()).isEqualTo(-1);
        assertThat(result.dedupKey()).isEqualTo("11680-9160|2026-09-15|84.96|-1|101");
    }

    @Test
    void 동이_없으면_빈_문자열이고_구분자는_유지한다() {
        Normalized result = normalized(trade().aptDong(null).build());

        assertThat(result.aptDong()).isEmpty();
        assertThat(result.dedupKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|");
    }

    @Test
    void 키_값의_앞뒤_공백을_제거한다() {
        Normalized result = normalized(trade().aptSeq(" 11680-9160 ").aptDong(" 101 ").floor(" 12 ").build());

        assertThat(result.dedupKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
    }

    @Test
    void 면적과_층이_없으면_빈_문자열_키와_NULL_값이다() {
        Normalized result = normalized(trade().area(null).floor(null).build());

        assertThat(result.dedupKey()).isEqualTo("11680-9160|2026-09-15|||101");
        assertThat(result.exclusiveArea()).isNull();
        assertThat(result.floor()).isNull();
    }

    @Test
    void 가격은_쉼표와_공백을_제거한_만원_정수다() {
        assertThat(normalized(trade().dealAmount(" 1,234 ").build()).price()).isEqualTo(1234L);
        assertThat(normalized(trade().dealAmount("125, 000").build()).price()).isEqualTo(125_000L);
    }

    @Test
    void 해제는_cdealType이_있으면_참이고_해제일은_yy_MM_dd를_파싱한다() {
        Normalized result = normalized(trade().canceled("O", "26.09.20").build());

        assertThat(result.canceled()).isTrue();
        assertThat(result.canceledDate()).isEqualTo(LocalDate.of(2026, 9, 20));
    }

    @ParameterizedTest
    @ValueSource(strings = {"??", "2026-09-20", "26.02.30", "26.9.20"})
    void 해제일을_해석하지_못하면_해제일만_NULL이고_결손이_아니다(String cancellationDay) {
        Normalized result = normalized(trade().canceled("O", cancellationDay).build());

        assertThat(result.canceled()).isTrue();
        assertThat(result.canceledDate()).isNull();
    }

    @Test
    void 해제가_아니면_cdealDay가_있어도_해제일은_NULL이다() {
        Normalized result = normalized(trade().canceled(null, "26.09.20").build());

        assertThat(result.canceled()).isFalse();
        assertThat(result.canceledDate()).isNull();
    }

    @Test
    void aptSeq가_없으면_INVALID_FIELD이고_RAW_키다() {
        AptTradeItem item = trade().aptSeq(null).build();

        Invalid result = invalid(item);

        assertThat(result.reason()).isEqualTo(GapReasonCode.INVALID_FIELD);
        assertThat(result.gapKey()).startsWith("RAW:").hasSize(68)
                .isEqualTo(RawGapKey.of(TradeNormalizer.payload(item)));
    }

    @Test
    void 계약일이_없거나_날짜가_아니면_INVALID_FIELD이고_RAW_키다() {
        assertThat(invalid(trade().dealDay(null).build()).gapKey()).startsWith("RAW:");
        assertThat(invalid(trade().dealDay("30").dealMonth("2").build()).reason())
                .isEqualTo(GapReasonCode.INVALID_FIELD);
        assertThat(invalid(trade().dealDay("x").build()).gapKey()).startsWith("RAW:");
    }

    @Test
    void aptSeq_20자_aptDong_30자를_넘으면_INVALID_FIELD다() {
        assertThat(invalid(trade().aptSeq("1".repeat(21)).build()).reason()).isEqualTo(GapReasonCode.INVALID_FIELD);
        assertThat(invalid(trade().aptDong("동".repeat(31)).build()).reason()).isEqualTo(GapReasonCode.INVALID_FIELD);
        assertThat(normalized(trade().aptSeq("1".repeat(20)).aptDong("동".repeat(30)).build())).isNotNull();
    }

    @Test
    void dedup_key가_200자를_넘으면_INVALID_FIELD이고_RAW_키다() {
        Invalid result = invalid(trade().area("9".repeat(200)).build());

        assertThat(result.reason()).isEqualTo(GapReasonCode.INVALID_FIELD);
        assertThat(result.gapKey()).startsWith("RAW:");
    }

    @Test
    void 가격_숫자_해석_실패는_PARSE_ERROR이고_gap_key는_dedup_key다() {
        Invalid result = invalid(trade().dealAmount("abc").build());

        assertThat(result.reason()).isEqualTo(GapReasonCode.PARSE_ERROR);
        assertThat(result.gapKey()).isEqualTo("11680-9160|2026-09-15|84.96|12|101");
        assertThat(result.detail()).contains("dealAmount");
    }

    @Test
    void 가격이_없으면_NULL로_저장하지_않고_PARSE_ERROR다() {
        assertThat(invalid(trade().dealAmount(null).build()).reason()).isEqualTo(GapReasonCode.PARSE_ERROR);
        assertThat(invalid(trade().dealAmount("-5").build()).reason()).isEqualTo(GapReasonCode.PARSE_ERROR);
    }

    @Test
    void 면적_층_숫자_해석_실패는_PARSE_ERROR다() {
        Invalid area = invalid(trade().area("abc").build());
        Invalid floor = invalid(trade().floor("1.5").build());
        Invalid overflow = invalid(trade().area("1000000").build());

        assertThat(area.reason()).isEqualTo(GapReasonCode.PARSE_ERROR);
        assertThat(area.gapKey()).isEqualTo("11680-9160|2026-09-15|abc|12|101");
        assertThat(floor.reason()).isEqualTo(GapReasonCode.PARSE_ERROR);
        assertThat(floor.detail()).contains("floor");
        assertThat(overflow.reason()).isEqualTo(GapReasonCode.PARSE_ERROR);
    }

    @Test
    void payload는_API_원문_필드명이고_공백을_제거하며_빈_값은_뺀다() {
        AptTradeItem item = trade().aptDong("  ").canceled("O", "26.09.20").build();

        Map<String, String> payload = TradeNormalizer.payload(item);

        assertThat(payload).containsOnlyKeys(
                "sggCd", "umdCd", "umdNm", "aptNm", "aptSeq", "dealYear", "dealMonth", "dealDay",
                "dealAmount", "excluUseAr", "floor", "cdealType", "cdealDay", "roadNm", "roadNmBonbun",
                "roadNmBubun"
        );
        assertThat(payload).containsEntry("excluUseAr", "84.9612")
                .containsEntry("cdealDay", "26.09.20")
                .containsEntry("roadNmBonbun", "00160");
        assertThat(TradeNormalizer.payload(trade().build())).containsEntry("aptDong", "101").hasSize(15);
    }

    @Test
    void 해제일_파서는_2000년대로_본다() {
        assertThat(TradeNormalizer.cancellationDay("06.01.02")).isEqualTo(LocalDate.of(2006, 1, 2));
        assertThat(TradeNormalizer.cancellationDay(null)).isNull();
    }

    private static Normalized normalized(AptTradeItem item) {
        TradeNormalizer.Result result = TradeNormalizer.normalize(item);
        assertThat(result).isInstanceOf(Normalized.class);
        return (Normalized) result;
    }

    private static Invalid invalid(AptTradeItem item) {
        TradeNormalizer.Result result = TradeNormalizer.normalize(item);
        assertThat(result).isInstanceOf(Invalid.class);
        return (Invalid) result;
    }
}
