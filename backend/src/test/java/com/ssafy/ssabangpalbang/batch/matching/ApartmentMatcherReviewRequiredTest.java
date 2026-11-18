package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Matched;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Unmatched;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncProcessor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-226 매처 정책(match-v2): 부분일치는 후보가 1개여도 저장하지 않고 {@code REVIEW_REQUIRED}(후보 id) 결손으로 둔다.
 * 같은 도로명 키에 여러 단지가 있으면 단지명으로 확정하고, 이름도 같으면 {@code AMBIGUOUS_MATCH}다(첫 후보 임의 선택 없음).
 * 개포자이르네(언주로7길 6, 2022) ↔ 개포자이아파트(개포로109길 69, 2004), 개포주공6·7단지 사례를 본뜬 가짜 값이다.
 */
class ApartmentMatcherReviewRequiredTest {

    private static final String GAEPO = "1168010300";
    private static final String GANGNAM = "11680";
    private static final long GAEPO_XI = 501;
    private static final long JUGONG_6 = 601;
    private static final long JUGONG_7 = 602;

    private static final ApartmentRow GAEPO_XI_ROW = new ApartmentRow(
            GAEPO_XI, "개포자이아파트", "서울특별시 강남구 개포로109길 69", "개포동", GAEPO, GANGNAM
    );

    @Test
    void 매처_버전은_match_v2다() {
        assertThat(ApartmentMatcher.MATCHER_VERSION).isEqualTo("match-v2");
    }

    @Test
    void 개포자이르네_원문은_같은_법정동_부분일치_후보_1개여도_저장하지_않고_REVIEW_REQUIRED다() {
        ApartmentMatcher matcher = matcher(List.of(GAEPO_XI_ROW), List.of());

        MatchResult result = matcher.match(input("개포자이르네", "11680-9001", "", "언주로7길", "00006", "00000"));

        assertThat(result).isInstanceOf(Unmatched.class);
        Unmatched unmatched = (Unmatched) result;
        assertThat(unmatched.reasonCode()).isEqualTo(GapReasonCode.REVIEW_REQUIRED);
        assertThat(unmatched.candidateIds()).containsExactly(GAEPO_XI);
        assertThat(unmatched.detail()).contains("stage=NAME_PARTIAL", "candidates=1");
        assertThat(unmatched.matcherVersion()).isEqualTo("match-v2");
    }

    @Test
    void 부분일치_결손은_160_Processor에서_단지_매칭_실패로_후보_id를_앞에_붙여_남는다() {
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher(List.of(GAEPO_XI_ROW), List.of()));

        TransactionSyncItem item = processor.process(trade("개포자이르네", "11680-9001", "언주로7길", "00006"));

        assertThat(item).isInstanceOf(TransactionSyncItem.Gap.class);
        TransactionSyncItem.Gap gap = (TransactionSyncItem.Gap) item;
        assertThat(gap.reason()).isEqualTo(GapReasonCode.REVIEW_REQUIRED);
        assertThat(gap.matchingFailure()).as("저장된 같은 거래는 D2처럼 떼어낸다").isTrue();
        assertThat(gap.detail()).startsWith(ApartmentGapReason.CANDIDATE_IDS_PREFIX + GAEPO_XI + " ");
        assertThat(ApartmentGapReason.candidateApartmentIds(gap.detail())).containsExactly(GAEPO_XI);
        assertThat(gap.payload()).containsEntry("jibun", "1234").containsEntry("buildYear", "2022");
    }

    @Test
    void 관리자가_수동_규칙으로_확정하면_MANUAL_RULE로_저장된다() {
        ApartmentMatcher matcher = matcher(List.of(GAEPO_XI_ROW), List.of(new MatchRuleRow("11680-9001", "", GAEPO_XI)));

        assertThat(matcher.match(input("개포자이르네", "11680-9001", "", "언주로7길", "00006", "00000")))
                .isEqualTo(new Matched(GAEPO_XI, MatchMethod.MANUAL_RULE, "match-v2"));
        assertThat(matcher.matchByRule("11680-9001", "101"))
                .as("동 규칙이 없으면 단지 전체 규칙")
                .isEqualTo(new Matched(GAEPO_XI, MatchMethod.MANUAL_RULE, "match-v2"));
        assertThat(matcher.matchByRule("11680-9002", "")).isNull();
    }

    @Test
    void 지운_규칙의_아파트만_부분일치_후보면_APARTMENT_NOT_FOUND다() {
        ApartmentMatcher matcher = matcher(
                List.of(GAEPO_XI_ROW),
                List.of(new MatchRuleRow("11680-9001", "", GAEPO_XI, true))
        );

        Unmatched result = (Unmatched) matcher.match(input("개포자이르네", "11680-9001", "", null, null, null));

        assertThat(result.reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(result.detail()).contains("삭제된 수동 매칭 규칙", "apartmentId=" + GAEPO_XI);
        assertThat(result.candidateIds()).isEmpty();
    }

    @Test
    void 같은_도로명_키에_개포주공6_7단지가_있으면_단지명으로_6단지를_ROAD_ADDRESS로_확정한다() {
        ApartmentMatcher matcher = matcher(List.of(
                new ApartmentRow(JUGONG_7, "개포주공7단지", "서울특별시 강남구 개포로 311", "개포동", GAEPO, GANGNAM),
                new ApartmentRow(JUGONG_6, "개포주공6단지", "서울특별시 강남구 개포로 311", "개포동", GAEPO, GANGNAM)
        ), List.of());

        assertThat(matcher.match(input("개포주공6단지", "11680-6", "", "개포로", "00311", "00000")))
                .isEqualTo(new Matched(JUGONG_6, MatchMethod.ROAD_ADDRESS, "match-v2"));
        assertThat(matcher.snapshot().roadCandidateIds(GANGNAM, "개포로", "00311", "00000"))
                .containsExactly(JUGONG_6, JUGONG_7);
    }

    @Test
    void 같은_도로명_키에_이름도_같으면_첫_후보를_고르지_않고_AMBIGUOUS_MATCH다() {
        ApartmentMatcher matcher = matcher(List.of(
                new ApartmentRow(JUGONG_7, "개포주공", "서울특별시 강남구 개포로 311", "개포동", GAEPO, GANGNAM),
                new ApartmentRow(JUGONG_6, "개포주공", "서울특별시 강남구 개포로 311", "개포동", GAEPO, GANGNAM)
        ), List.of());

        Unmatched result = (Unmatched) matcher.match(input("개포주공", "11680-6", "", "개포로", "00311", "00000"));

        assertThat(result.reasonCode()).isEqualTo(GapReasonCode.AMBIGUOUS_MATCH);
        assertThat(result.candidateIds()).containsExactly(JUGONG_6, JUGONG_7);
        assertThat(result.detail()).contains("stage=ROAD_ADDRESS");
    }

    private static ApartmentMatcher matcher(List<ApartmentRow> apartments, List<MatchRuleRow> rules) {
        return new ApartmentMatcher(ApartmentMatchSnapshot.of(apartments, rules));
    }

    private static TradeMatchInput input(
            String aptNm,
            String aptSeq,
            String aptDong,
            String roadNm,
            String bonbun,
            String bubun
    ) {
        return new TradeMatchInput(GANGNAM, "10300", "개포동", aptNm, aptSeq, aptDong, roadNm, bonbun, bubun);
    }

    private static AptTradeItem trade(String aptNm, String aptSeq, String roadNm, String bonbun) {
        return new AptTradeItem(
                aptNm, aptSeq, "2023", "5", "2", "250,000", "84.97", "9", null, roadNm, bonbun, "00000",
                GANGNAM, "10300", null, null, "개포동", "1234", "2022"
        );
    }
}
