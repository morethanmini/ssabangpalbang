package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Matched;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Unmatched;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-238 병합 흡수 별칭 매칭: 흡수된 단지코드의 주소·이름이 대표 아파트 id의 후보로 인덱스에 들어가고, 같은 아파트가
 * 한 단계에 여러 번 후보로 나와도 모호하지 않다. 등촌우성 101동(대표 2107)·102동(흡수) 사례를 본뜬 가짜 값이다.
 */
class ApartmentMatcherAliasTest {

    private static final String VERSION = ApartmentMatcher.MATCHER_VERSION;
    private static final String GANGSEO = "11500";
    private static final String DEUNGCHON_UMD = "10400";
    private static final String DEUNGCHON = GANGSEO + DEUNGCHON_UMD;
    private static final long REPRESENTATIVE = 2107;

    private static final ApartmentRow REPRESENTATIVE_ROW = new ApartmentRow(
            REPRESENTATIVE, "등촌우성101동", "서울특별시 강서구 화곡로68길 115", "등촌동", DEUNGCHON, GANGSEO
    );
    /** 흡수된 102동 단지코드의 별칭. id는 대표 아파트 id다. */
    private static final ApartmentRow ABSORBED_ALIAS = new ApartmentRow(
            REPRESENTATIVE, "등촌우성102동", "서울특별시 강서구 화곡로68길 103", "등촌동", DEUNGCHON, GANGSEO
    );

    @Test
    void 흡수된_단지의_도로명으로_온_거래는_대표에_ROAD_ADDRESS로_매칭된다() {
        ApartmentMatcher matcher = matcher(List.of(REPRESENTATIVE_ROW), List.of(ABSORBED_ALIAS), List.of());

        MatchResult result = matcher.match(trade("등촌우성", "11500-49", "102", "화곡로68길", "00103"));

        assertThat(result).isEqualTo(new Matched(REPRESENTATIVE, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 별칭이_없으면_같은_거래가_도로명_단계에서_매칭되지_않는다() {
        ApartmentMatcher matcher = matcher(List.of(REPRESENTATIVE_ROW), List.of(), List.of());

        MatchResult result = matcher.match(trade("등촌우성", "11500-49", "102", "화곡로68길", "00103"));

        // 도로명(103)은 대표 주소(115)와 달라 후보가 없고, 단지명 부분일치로 넘어간다(match-v2: 저장하지 않고 검토 필요).
        assertThat(result).isInstanceOf(MatchResult.Unmatched.class);
        MatchResult.Unmatched unmatched = (MatchResult.Unmatched) result;
        assertThat(unmatched.reasonCode()).isEqualTo(GapReasonCode.REVIEW_REQUIRED);
        assertThat(unmatched.candidateIds()).containsExactly(REPRESENTATIVE);
    }

    @Test
    void 대표와_별칭이_같은_도로명이어도_같은_아파트라_모호하지_않다() {
        ApartmentRow sameRoadAlias = new ApartmentRow(
                REPRESENTATIVE, "등촌우성102동", "서울특별시 강서구 화곡로68길 115", "등촌동", DEUNGCHON, GANGSEO
        );
        ApartmentMatcher matcher = matcher(List.of(REPRESENTATIVE_ROW), List.of(sameRoadAlias), List.of());

        MatchResult result = matcher.match(trade("다른이름", "11500-49", "101", "화곡로68길", "00115"));

        assertThat(result).isEqualTo(new Matched(REPRESENTATIVE, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 도로명이_없는_거래는_흡수된_단지명으로_NAME_매칭된다() {
        ApartmentMatcher matcher = matcher(List.of(REPRESENTATIVE_ROW), List.of(ABSORBED_ALIAS), List.of());

        MatchResult result = matcher.match(trade("등촌우성102동", "11500-49", "102", null, null));

        assertThat(result).isEqualTo(new Matched(REPRESENTATIVE, MatchMethod.NAME, VERSION));
    }

    @Test
    void 다른_아파트와_도로명이_겹치면_AMBIGUOUS이고_후보_id는_중복없이_오름차순이다() {
        ApartmentRow other = new ApartmentRow(
                3000, "화곡로오피스텔형", "서울특별시 강서구 화곡로68길 103", "등촌동", DEUNGCHON, GANGSEO
        );
        ApartmentRow sameRoadAlias = new ApartmentRow(
                REPRESENTATIVE, "등촌우성102동 상가", "서울특별시 강서구 화곡로68길 103", "등촌동", DEUNGCHON, GANGSEO
        );
        ApartmentMatcher matcher = matcher(
                List.of(other, REPRESENTATIVE_ROW), List.of(ABSORBED_ALIAS, sameRoadAlias), List.of()
        );

        MatchResult ambiguous = matcher.match(trade("없는단지", "11500-49", "102", "화곡로68길", "00103"));
        MatchResult byName = matcher.match(trade("등촌우성102동", "11500-49", "102", "화곡로68길", "00103"));

        assertThat(ambiguous).isInstanceOf(Unmatched.class);
        Unmatched unmatched = (Unmatched) ambiguous;
        assertThat(unmatched.reasonCode()).isEqualTo(GapReasonCode.AMBIGUOUS_MATCH);
        assertThat(unmatched.candidateIds()).containsExactly(REPRESENTATIVE, 3000L);
        assertThat(unmatched.detail()).contains("candidates=2");
        assertThat(byName).isEqualTo(new Matched(REPRESENTATIVE, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 병합_후_단지_전체_규칙이면_101동_102동_거래가_모두_대표로_간다() {
        ApartmentMatcher matcher = matcher(
                List.of(REPRESENTATIVE_ROW), List.of(ABSORBED_ALIAS),
                List.of(new MatchRuleRow("11500-49", "", REPRESENTATIVE))
        );

        assertThat(matcher.match(trade("등촌우성", "11500-49", "101", "화곡로68길", "00115")))
                .isEqualTo(new Matched(REPRESENTATIVE, MatchMethod.MANUAL_RULE, VERSION));
        assertThat(matcher.match(trade("등촌우성", "11500-49", "102", "화곡로68길", "00103")))
                .isEqualTo(new Matched(REPRESENTATIVE, MatchMethod.MANUAL_RULE, VERSION));
    }

    @Test
    void 별칭은_아파트_수에_세지_않고_별칭_수로_센다() {
        ApartmentMatchSnapshot snapshot = ApartmentMatchSnapshot.of(
                List.of(REPRESENTATIVE_ROW), List.of(ABSORBED_ALIAS), List.of()
        );

        assertThat(snapshot.apartmentCount()).isEqualTo(1);
        assertThat(snapshot.aliasCount()).isEqualTo(1);
        assertThat(snapshot.byRoadKey(ApartmentMatchSnapshot.roadKey(GANGSEO, "화곡로68길|103|0")))
                .extracting(ApartmentMatchSnapshot.Candidate::id)
                .containsExactly(REPRESENTATIVE);
    }

    private static ApartmentMatcher matcher(
            List<ApartmentRow> apartments,
            List<ApartmentRow> aliases,
            List<MatchRuleRow> rules
    ) {
        return new ApartmentMatcher(ApartmentMatchSnapshot.of(apartments, aliases, rules));
    }

    private static TradeMatchInput trade(
            String aptNm,
            String aptSeq,
            String aptDong,
            String roadNm,
            String bonbun
    ) {
        return new TradeMatchInput(
                GANGSEO, DEUNGCHON_UMD, "등촌동", aptNm, aptSeq, aptDong, roadNm, bonbun, roadNm == null ? null : "00000"
        );
    }
}
