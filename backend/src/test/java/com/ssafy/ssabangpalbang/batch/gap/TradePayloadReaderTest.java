package com.ssafy.ssabangpalbang.batch.gap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import org.junit.jupiter.api.Test;

import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-161: 160이 저장한 결손 payload(API 원문 필드명)를 그대로 {@link AptTradeItem}으로 되돌리는지 확인한다.
 * 값은 모두 가짜다.
 */
class TradePayloadReaderTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void 계약_17개_필드를_AptTradeItem으로_읽는다() {
        AptTradeItem item = TradePayloadReader.read("""
                {"aptDong":"101","aptNm":"백육십일아파트","aptSeq":"11680-9161","cdealDay":"26.09.20","cdealType":"O",
                 "dealAmount":"285,000","dealDay":"15","dealMonth":"9","dealYear":"2026","excluUseAr":"84.9612",
                 "floor":"12","roadNm":"백육십일로","roadNmBonbun":"00161","roadNmBubun":"00000","sggCd":"11680",
                 "umdCd":"10100","umdNm":"역삼동"}
                """);

        assertThat(item).isEqualTo(new AptTradeItem(
                "백육십일아파트", "11680-9161", "2026", "9", "15", "285,000", "84.9612", "12", "O",
                "백육십일로", "00161", "00000", "11680", "10100", "101", "26.09.20", "역삼동"
        ));
    }

    @Test
    void Writer가_저장한_payload를_읽으면_원래_항목과_같다() throws Exception {
        AptTradeItem original = new AptTradeItem(
                "백육십일아파트", "11680-9161", "2026", "9", "15", "285,000", "84.9612", "12", null,
                "백육십일로", "00161", "00000", "11680", "10100", "101", null, "역삼동"
        );
        // 160 Writer와 같은 방식(키 정렬 JSON)으로 직렬화한다.
        String json = OBJECT_MAPPER.writeValueAsString(new TreeMap<>(TradeNormalizer.payload(original)));

        assertThat(TradePayloadReader.read(json)).isEqualTo(original);
    }

    @Test
    void 없는_필드는_null이고_공백만_있는_값도_null이다() {
        AptTradeItem item = TradePayloadReader.read("""
                {"aptSeq":"  11680-9161  ","aptNm":"   ","dealYear":"2026","floor":null}
                """);

        assertThat(item.aptSeq()).isEqualTo("11680-9161");
        assertThat(item.aptName()).isNull();
        assertThat(item.floor()).isNull();
        assertThat(item.dealDay()).isNull();
        assertThat(item.aptDong()).isNull();
    }

    @Test
    void 계약에_없는_필드는_무시한다() {
        AptTradeItem item = TradePayloadReader.read("""
                {"aptSeq":"11680-9161","rgstDate":"26.10.01"}
                """);

        assertThat(item.aptSeq()).isEqualTo("11680-9161");
    }

    @Test
    void 객체가_아니거나_문자열이_아닌_값이면_계약_위반으로_거부한다() {
        assertThatThrownBy(() -> TradePayloadReader.read("[]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradePayloadReader.read("\"text\"")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradePayloadReader.read("{\"aptSeq\":11680}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradePayloadReader.read("{\"aptSeq\":{\"v\":\"1\"}}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradePayloadReader.read("{")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradePayloadReader.read("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradePayloadReader.read(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 빈_객체는_모든_필드가_null이다() {
        assertThat(TradePayloadReader.read("{}")).isEqualTo(new AptTradeItem(
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null
        ));
    }
}
