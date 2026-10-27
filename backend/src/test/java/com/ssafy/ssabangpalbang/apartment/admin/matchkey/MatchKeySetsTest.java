package com.ssafy.ssabangpalbang.apartment.admin.matchkey;

import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-227 후속: 관리자 응답 기준 값의 key·display·raw 규칙(스펙 Contracts {@code MatchKeySet})과 결손 묶음의 같은 값 아파트·현재
 * 판정. 값은 모두 가짜다.
 */
class MatchKeySetsTest {

    private static final AptTradeItem UNMATCHED =
            trade("11680", "10100", "역삼동", "상지리츠빌", "언주로", "00320", "00000");

    @Test
    void 원문_기준_값은_정제_키_표시_값_원래_값을_준다() {
        MatchKeySet keys = MatchKeySets.ofTrade(trade("11680", "11000", "압구정동", "한양3", "압구정로", "00321", "00000"));

        assertThat(keys.roadAddress()).isEqualTo(
                new MatchKeyValue("11680|압구정로|321|0", "강남구 압구정로 321", "압구정로 00321-00000")
        );
        assertThat(keys.legalDong()).isEqualTo(new MatchKeyValue("1168011000", "압구정동", "압구정동 (1168011000)"));
        assertThat(keys.name()).isEqualTo(new MatchKeyValue("한양3", "한양3", "한양3"));
    }

    @Test
    void 아파트_기준_값은_주소_동_이름_법정동코드_시군구로_계산한다() {
        MatchKeySet keys = MatchKeySets.ofApartment(
                "압구정한양3단지", "서울특별시 강남구 압구정로 401", "압구정동", "1168011000", "11680"
        );

        assertThat(keys.roadAddress()).isEqualTo(
                new MatchKeyValue("11680|압구정로|401|0", "강남구 압구정로 401", "서울특별시 강남구 압구정로 401")
        );
        assertThat(keys.legalDong()).isEqualTo(new MatchKeyValue("1168011000", "압구정동", "압구정동 (1168011000)"));
        assertThat(keys.name()).isEqualTo(new MatchKeyValue("한양3", "한양3", "압구정한양3단지"));
    }

    @Test
    void 도로명_표시는_구_이름_도로명_본번이고_부번이_있으면_붙인다() {
        assertThat(MatchKeySets.ofApartment("도곡렉슬", "서울특별시 강남구 도곡로18길 34", "도곡동", "1168011800", "11680")
                .roadAddress().display()).isEqualTo("강남구 도곡로18길 34");
        assertThat(MatchKeySets.ofTrade(trade("11680", "11800", "도곡동", "렉슬", "도곡로18길", "00034", "00002"))
                .roadAddress()).isEqualTo(new MatchKeyValue("11680|도곡로18길|34|2", "강남구 도곡로18길 34-2", "도곡로18길 00034-00002"));
        assertThat(MatchKeySets.roadDisplay("41135|판교역로|235|0")).as("서울 구 코드가 아니면 시군구 코드 그대로")
                .isEqualTo("41135 판교역로 235");
    }

    @Test
    void 원문_도로명_원래_값은_빈_조각과_구분자를_생략한다() {
        assertThat(MatchKeySets.ofTrade(trade("11680", "10100", "역삼동", "역삼", "언주로", "00320", null))
                .roadAddress().raw()).isEqualTo("언주로 00320");
        assertThat(MatchKeySets.ofTrade(trade("11680", "10100", "역삼동", "역삼", null, "00320", "00000"))
                .roadAddress()).isEqualTo(new MatchKeyValue(null, null, null));
    }

    @Test
    void 원문_코드가_5자리_숫자가_아니면_세_key와_display가_null이고_원래_값은_남는다() {
        MatchKeySet keys = MatchKeySets.ofTrade(trade("1168", "10100", "역삼동", "상지리츠빌", "언주로", "00320", "00000"));

        assertThat(keys.roadAddress()).isEqualTo(new MatchKeyValue(null, null, "언주로 00320-00000"));
        assertThat(keys.legalDong()).isEqualTo(new MatchKeyValue(null, null, "역삼동 (116810100)"));
        assertThat(keys.name()).isEqualTo(new MatchKeyValue(null, null, "상지리츠빌"));
    }

    @Test
    void 아파트_주소가_도로명_형식이_아니면_도로명_key와_display가_null이고_원래_주소를_준다() {
        MatchKeySet keys = MatchKeySets.ofApartment("은마", "서울특별시 강남구 대치동 316", null, "1168010600", "11680");

        assertThat(keys.roadAddress()).isEqualTo(new MatchKeyValue(null, null, "서울특별시 강남구 대치동 316"));
        assertThat(keys.legalDong()).as("동 이름이 없으면 display는 코드, raw는 코드만")
                .isEqualTo(new MatchKeyValue("1168010600", "1168010600", "1168010600"));
    }

    @Test
    void 같은_값의_아파트가_없으면_APARTMENT_NOT_FOUND이고_목록은_비어_있다() {
        MatchKeyCompare compare = MatchKeySets.compare(UNMATCHED, 1, snapshot(List.of(), List.of(), List.of()));

        assertThat(compare.source().roadAddress().key()).isEqualTo("11680|언주로|320|0");
        assertThat(compare.source().legalDong().key()).isEqualTo("1168010100");
        assertThat(compare.source().name().key()).isEqualTo("상지리츠빌");
        assertThat(compare.sourceVariantCount()).isEqualTo(1);
        assertThat(compare.sameRoadApartmentIds()).isEmpty();
        assertThat(compare.sameNameApartmentIds()).isEmpty();
        assertThat(compare.verdict()).isEqualTo(
                new MatchKeyCompare.Verdict(false, null, null, "APARTMENT_NOT_FOUND", List.of())
        );
    }

    @Test
    void 같은_도로명_아파트가_하나면_ROAD_ADDRESS로_연결된다() {
        MatchKeyCompare compare = MatchKeySets.compare(UNMATCHED, 1, snapshot(
                List.of(new ApartmentRow(4001, "새아파트", "서울특별시 강남구 언주로 320", "역삼동", "1168010100", "11680")),
                List.of(),
                List.of()
        ));

        assertThat(compare.sameRoadApartmentIds()).containsExactly(4001L);
        assertThat(compare.sameNameApartmentIds()).isEmpty();
        assertThat(compare.verdict()).isEqualTo(new MatchKeyCompare.Verdict(true, "ROAD_ADDRESS", 4001L, null, List.of()));
    }

    @Test
    void 같은_도로명_아파트가_여럿이고_이름으로_좁히지_못하면_AMBIGUOUS_MATCH다() {
        MatchKeyCompare compare = MatchKeySets.compare(UNMATCHED, 2, snapshot(
                List.of(
                        new ApartmentRow(12, "가동", "서울특별시 강남구 언주로 320", "역삼동", "1168010100", "11680"),
                        new ApartmentRow(11, "나동", "서울 강남구 언주로 320", "역삼동", "1168010100", "11680")
                ),
                List.of(),
                List.of()
        ));

        assertThat(compare.sourceVariantCount()).isEqualTo(2);
        assertThat(compare.sameRoadApartmentIds()).containsExactly(11L, 12L);
        assertThat(compare.verdict().matched()).isFalse();
        assertThat(compare.verdict().reasonCode()).isEqualTo("AMBIGUOUS_MATCH");
        assertThat(compare.verdict().candidateApartmentIds()).containsExactly(11L, 12L);
    }

    @Test
    void 흡수_별칭의_같은_이름도_대표_아파트_id로_찾고_NAME으로_연결된다() {
        MatchKeyCompare compare = MatchKeySets.compare(UNMATCHED, 1, snapshot(
                List.of(new ApartmentRow(7, "다른이름", "서울특별시 강남구 테헤란로 1", "역삼동", "1168010100", "11680")),
                List.of(new ApartmentRow(7, "상지리츠빌", null, "역삼동", "1168010100", "11680")),
                List.of()
        ));

        assertThat(compare.sameRoadApartmentIds()).isEmpty();
        assertThat(compare.sameNameApartmentIds()).containsExactly(7L);
        assertThat(compare.verdict()).isEqualTo(new MatchKeyCompare.Verdict(true, "NAME", 7L, null, List.of()));
    }

    @Test
    void 같은_값의_아파트가_지운_규칙의_아파트면_APARTMENT_NOT_FOUND이고_목록은_남는다() {
        MatchKeyCompare compare = MatchKeySets.compare(UNMATCHED, 1, snapshot(
                List.of(new ApartmentRow(4001, "새아파트", "서울특별시 강남구 언주로 320", "역삼동", "1168010100", "11680")),
                List.of(),
                List.of(new MatchRuleRow("11680-499", "", 4001, true))
        ));

        assertThat(compare.sameRoadApartmentIds()).containsExactly(4001L);
        assertThat(compare.verdict().reasonCode()).isEqualTo("APARTMENT_NOT_FOUND");
    }

    @Test
    void 살아_있는_수동_규칙이_있으면_MANUAL_RULE로_연결된다() {
        MatchKeyCompare compare = MatchKeySets.compare(UNMATCHED, 1, snapshot(
                List.of(new ApartmentRow(9, "규칙단지", "서울특별시 강남구 테헤란로 9", "역삼동", "1168010100", "11680")),
                List.of(),
                List.of(new MatchRuleRow("11680-499", "", 9))
        ));

        assertThat(compare.verdict()).isEqualTo(new MatchKeyCompare.Verdict(true, "MANUAL_RULE", 9L, null, List.of()));
    }

    @Test
    void 단지명_일부만_같은_아파트는_REVIEW_REQUIRED다() {
        MatchKeyCompare compare = MatchKeySets.compare(UNMATCHED, 1, snapshot(
                List.of(new ApartmentRow(5, "상지리츠빌카일룸", null, "역삼동", "1168010100", "11680")),
                List.of(),
                List.of()
        ));

        assertThat(compare.sameNameApartmentIds()).isEmpty();
        assertThat(compare.verdict().reasonCode()).isEqualTo("REVIEW_REQUIRED");
        assertThat(compare.verdict().candidateApartmentIds()).containsExactly(5L);
    }

    @Test
    void 원문_코드가_잘못되면_INVALID_FIELD이고_같은_값_목록은_비어_있다() {
        AptTradeItem invalid = trade("1168", "10100", "역삼동", "상지리츠빌", "언주로", "00320", "00000");
        MatchKeyCompare compare = MatchKeySets.compare(invalid, 1, snapshot(
                List.of(new ApartmentRow(4001, "상지리츠빌", "서울특별시 강남구 언주로 320", "역삼동", "1168010100", "11680")),
                List.of(),
                List.of()
        ));

        assertThat(compare.source().roadAddress().key()).isNull();
        assertThat(compare.sameRoadApartmentIds()).isEmpty();
        assertThat(compare.sameNameApartmentIds()).isEmpty();
        assertThat(compare.verdict().reasonCode()).isEqualTo("INVALID_FIELD");
    }

    @Test
    void 매처_입력은_수집과_같은_필드_매핑이다() {
        assertThat(MatchKeySets.tradeInput(UNMATCHED)).satisfies(input -> {
            assertThat(input.sggCd()).isEqualTo("11680");
            assertThat(input.umdCd()).isEqualTo("10100");
            assertThat(input.umdNm()).isEqualTo("역삼동");
            assertThat(input.aptNm()).isEqualTo("상지리츠빌");
            assertThat(input.aptSeq()).isEqualTo("11680-499");
            assertThat(input.aptDong()).isEqualTo("101");
            assertThat(input.roadNm()).isEqualTo("언주로");
            assertThat(input.roadNmBonbun()).isEqualTo("00320");
            assertThat(input.roadNmBubun()).isEqualTo("00000");
        });
    }

    private static ApartmentMatchSnapshot snapshot(
            List<ApartmentRow> apartments,
            List<ApartmentRow> aliases,
            List<MatchRuleRow> rules
    ) {
        return ApartmentMatchSnapshot.of(apartments, aliases, rules);
    }

    private static AptTradeItem trade(
            String sggCd,
            String umdCd,
            String umdNm,
            String aptNm,
            String roadNm,
            String bonbun,
            String bubun
    ) {
        return new AptTradeItem(
                aptNm, "11680-499", "2026", "9", "1", "100,000", "84.97", "5", null, roadNm, bonbun, bubun, sggCd,
                umdCd, "101", null, umdNm
        );
    }
}
