package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Matched;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Unmatched;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * 스펙(docs/review/spec-apartment-matcher.md) I/O 매트릭스와 Acceptance Criteria를 순수 단위 테스트로 확인한다.
 */
class ApartmentMatcherTest {

    private static final String VERSION = ApartmentMatcher.MATCHER_VERSION;

    // 법정동코드(10자리) = sggCd + umdCd
    private static final String YEOKSAM = "1168010100";
    private static final String DAECHI = "1168010600";
    private static final String DOGOK = "1168011800";
    private static final String HWAGOK = "1150010300";

    // ---------------------------------------------------------------- 수동 규칙

    @Test
    void 수동_규칙_동_일치가_도로명보다_먼저다() {
        ApartmentMatcher matcher = matcher(
                List.of(
                        apartment(1, "등촌우성", "서울특별시 강서구 화곡로68길 115", "화곡동", HWAGOK),
                        apartment(2, "등촌우성", "서울특별시 강서구 화곡로68길 103", "화곡동", HWAGOK)
                ),
                List.of(new MatchRuleRow("11500-49", "101", 1))
        );

        MatchResult result = matcher.match(trade(HWAGOK, "화곡동", "등촌우성", "11500-49", "101",
                "화곡로68길", "00103", "00000"));

        assertThat(result).isEqualTo(new Matched(1, MatchMethod.MANUAL_RULE, VERSION));
    }

    @Test
    void 수동_규칙_동이_없으면_단지_전체_규칙을_쓴다() {
        ApartmentMatcher matcher = matcher(
                List.of(apartment(7, "다른단지", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)),
                List.of(new MatchRuleRow("X", "", 7))
        );

        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "아무이름", "X", "203", null, null, null)))
                .isEqualTo(new Matched(7, MatchMethod.MANUAL_RULE, VERSION));
    }

    @Test
    void 수동_규칙은_동_규칙이_단지_전체_규칙보다_우선한다() {
        ApartmentMatcher matcher = matcher(
                List.of(
                        apartment(1, "A단지", null, "역삼동", YEOKSAM),
                        apartment(2, "B단지", null, "역삼동", YEOKSAM)
                ),
                List.of(new MatchRuleRow("X", "101", 1), new MatchRuleRow("X", "", 2))
        );

        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "무관", "X", "101", null, null, null)))
                .isEqualTo(new Matched(1, MatchMethod.MANUAL_RULE, VERSION));
        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "무관", "X", "102", null, null, null)))
                .isEqualTo(new Matched(2, MatchMethod.MANUAL_RULE, VERSION));
        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "무관", " X ", null, null, null, null)))
                .isEqualTo(new Matched(2, MatchMethod.MANUAL_RULE, VERSION));
    }

    @Test
    void 수동_생성_아파트는_규칙이_생긴_다음_스냅샷부터_수동_규칙으로_매칭된다() {
        ApartmentRow manual = apartment(99, "K-apt미등록단지", null, null, null);
        TradeMatchInput input = trade(YEOKSAM, "역삼동", "K-apt미등록단지", "11680-9999", "", null, null, null);

        MatchResult before = matcher(List.of(manual), List.of()).match(input);
        MatchResult after = matcher(List.of(manual), List.of(new MatchRuleRow("11680-9999", "", 99)))
                .match(input);

        assertThat(before).isInstanceOf(Unmatched.class);
        assertThat(((Unmatched) before).reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(after).isEqualTo(new Matched(99, MatchMethod.MANUAL_RULE, VERSION));
    }

    @Test
    void 공백만_다른_수동_규칙이_서로_다른_단지를_가리키면_스냅샷을_만들지_않는다() {
        assertThatThrownBy(() -> ApartmentMatchSnapshot.of(
                List.of(),
                List.of(new MatchRuleRow("X", "101", 1), new MatchRuleRow("X ", "101", 2))
        )).isInstanceOf(IllegalStateException.class);
    }

    // ---------------------------------------------------------------- 지운 수동 규칙(2026-10-21 사용자 결정 D2)

    @Test
    void 지운_규칙의_아파트로_자동_매칭되면_APARTMENT_NOT_FOUND다() {
        ApartmentMatcher matcher = matcher(
                List.of(apartment(5, "역삼래미안퍼스티지", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)),
                List.of(new MatchRuleRow("X", "", 5, true))
        );

        MatchResult byRoad = matcher.match(trade(YEOKSAM, "역삼동", "다른이름", "X", "101", "역삼로", "314", "0"));
        MatchResult byName = matcher.match(trade(YEOKSAM, "역삼동", "래미안퍼스티지", "X", "", null, null, null));
        MatchResult byPartial = matcher.match(trade(YEOKSAM, "역삼동", "래미안", "X", "", null, null, null));

        assertThat(List.of(byRoad, byName, byPartial)).allSatisfy(result -> {
            assertThat(result).isInstanceOf(Unmatched.class);
            assertThat(((Unmatched) result).reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
            assertThat(((Unmatched) result).detail()).contains("삭제된 수동 매칭 규칙", "apartmentId=5");
        });
        assertThat(((Unmatched) byRoad).detail()).contains("stage=ROAD_ADDRESS");
        assertThat(((Unmatched) byName).detail()).contains("stage=NAME");
        assertThat(((Unmatched) byPartial).detail()).contains("stage=NAME_PARTIAL");
    }

    @Test
    void 지운_규칙은_다른_아파트로의_자동_매칭과_다른_aptSeq_거래를_막지_않는다() {
        ApartmentMatcher matcher = matcher(
                List.of(
                        apartment(5, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                        apartment(6, "역삼푸르지오", "서울특별시 강남구 역삼로 400", "역삼동", YEOKSAM)
                ),
                List.of(new MatchRuleRow("X", "", 5, true))
        );

        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "무관", "X", "", "역삼로", "400", "0")))
                .isEqualTo(new Matched(6, MatchMethod.ROAD_ADDRESS, VERSION));
        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "무관", "Y", "", "역삼로", "314", "0")))
                .as("다른 aptSeq").isEqualTo(new Matched(5, MatchMethod.ROAD_ADDRESS, VERSION));
        assertThat(matcher.match(road("무관", "역삼로", "314", "0")))
                .as("aptSeq 없음").isEqualTo(new Matched(5, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 같은_키에_살아_있는_규칙이_있으면_지운_규칙보다_우선한다() {
        ApartmentMatcher matcher = matcher(
                List.of(apartment(5, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)),
                List.of(new MatchRuleRow("X", "", 5, true), new MatchRuleRow("X", "", 5, true),
                        new MatchRuleRow("X", "", 5))
        );

        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "무관", "X", "101", "역삼로", "314", "0")))
                .as("관리자가 같은 규칙을 다시 만들면 다시 그 아파트에 붙는다")
                .isEqualTo(new Matched(5, MatchMethod.MANUAL_RULE, VERSION));
    }

    @Test
    void 지운_동_규칙과_지운_단지_전체_규칙은_모두_자동_매칭을_막고_살아_있는_단지_전체_규칙은_우선한다() {
        List<ApartmentRow> apartments = List.of(
                apartment(5, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(6, "역삼푸르지오", "서울특별시 강남구 역삼로 400", "역삼동", YEOKSAM)
        );
        ApartmentMatcher deletedBoth = matcher(apartments, List.of(
                new MatchRuleRow("X", "101", 5, true),
                new MatchRuleRow("X", "", 6, true)
        ));
        ApartmentMatcher liveComplex = matcher(apartments, List.of(
                new MatchRuleRow("X", "101", 5, true),
                new MatchRuleRow("X", "", 6)
        ));

        TradeMatchInput dong101ToFive = trade(YEOKSAM, "역삼동", "무관", "X", "101", "역삼로", "314", "0");
        TradeMatchInput dong101ToSix = trade(YEOKSAM, "역삼동", "무관", "X", "101", "역삼로", "400", "0");
        TradeMatchInput dong102ToFive = trade(YEOKSAM, "역삼동", "무관", "X", "102", "역삼로", "314", "0");

        assertThat(((Unmatched) deletedBoth.match(dong101ToFive)).reasonCode())
                .isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(((Unmatched) deletedBoth.match(dong101ToSix)).reasonCode())
                .as("단지 전체 키의 지운 규칙도 101동 거래에 적용된다").isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(deletedBoth.match(dong102ToFive))
                .as("101동 규칙은 102동 거래를 막지 않는다").isEqualTo(new Matched(5, MatchMethod.ROAD_ADDRESS, VERSION));
        assertThat(liveComplex.match(dong101ToFive))
                .as("살아 있는 단지 전체 규칙이 동의 지운 규칙보다 우선한다")
                .isEqualTo(new Matched(6, MatchMethod.MANUAL_RULE, VERSION));
    }

    @Test
    void 지운_규칙은_수동_매칭에_쓰지_않고_후보가_여럿인_AMBIGUOUS_MATCH는_그대로다() {
        ApartmentMatcher matcher = matcher(
                List.of(
                        apartment(1, "A", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                        apartment(2, "B", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
                ),
                List.of(new MatchRuleRow("X", "", 1, true))
        );

        MatchResult noAddress = matcher.match(trade(YEOKSAM, "역삼동", "없는단지", "X", "", null, null, null));
        MatchResult ambiguous = matcher.match(trade(YEOKSAM, "역삼동", "없음", "X", "", "역삼로", "314", "0"));

        assertThat(((Unmatched) noAddress).reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(((Unmatched) ambiguous).reasonCode()).isEqualTo(GapReasonCode.AMBIGUOUS_MATCH);
        assertThat(ApartmentMatchSnapshot.of(List.of(), List.of(
                new MatchRuleRow("X", "", 1, true), new MatchRuleRow("X ", "", 1, true), new MatchRuleRow("X", "", 2, true)
        )).deletedRuleCount()).as("같은 키·같은 아파트로 여러 번 지운 규칙은 1건").isEqualTo(2);
    }

    // ---------------------------------------------------------------- 도로명

    @Test
    void 도로명_후보가_하나면_도로명으로_매칭한다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(5, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));

        assertThat(matcher.match(road("다른이름", "역삼로", "314", "0")))
                .isEqualTo(new Matched(5, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 도로명_건물번호의_선행_0과_빈_부번을_정규화한다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(5, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));

        assertThat(matcher.match(road("다른이름", "역삼로", "00314", "00000")))
                .isEqualTo(new Matched(5, MatchMethod.ROAD_ADDRESS, VERSION));
        assertThat(matcher.match(road("다른이름", " 역삼 로 ", "314", null)))
                .isEqualTo(new Matched(5, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 카카오_약칭_주소로_등록한_수동_단지도_도로명으로_매칭한다() {
        // 223 수동 등록은 카카오 주소 검색의 약칭 주소("서울 강남구 …")를 그대로 저장할 수 있다(2026-10-26 검토 B High).
        ApartmentMatcher matcher = matcher(List.of(
                apartment(5, "역삼수동단지", "서울 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));

        assertThat(matcher.match(road("다른이름", "역삼로", "00314", "00000")))
                .isEqualTo(new Matched(5, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 약칭_주소와_정식_주소의_같은_도로명은_한_도로명_키다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(5, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(6, "역삼수동단지", "서울 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));

        assertThat(matcher.match(road("역삼수동단지", "역삼로", "314", "0")))
                .isEqualTo(new Matched(6, MatchMethod.ROAD_ADDRESS, VERSION));
        assertThat(matcher.match(road("다른이름", "역삼로", "314", "0")))
                .isInstanceOf(MatchResult.Unmatched.class)
                .extracting(result -> ((MatchResult.Unmatched) result).reasonCode())
                .isEqualTo(GapReasonCode.AMBIGUOUS_MATCH);
    }

    @Test
    void 도로명_후보가_여럿이면_단지명이_같은_하나로_확정한다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(10, "역삼푸르지오", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(20, "래미안대치팰리스(1단지)", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));

        assertThat(matcher.match(road("래미안 대치팰리스 아파트", "역삼로", "314", "0")))
                .isEqualTo(new Matched(20, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 도로명_후보_여럿이고_이름이_모두_다르면_다음_단계로_가지_않고_AMBIGUOUS다() {
        // id 30은 같은 법정동에 거래 단지명과 정규화 이름이 같다. NAME 단계로 넘어가면 30에 매칭되어 버린다.
        ApartmentMatcher matcher = matcher(List.of(
                apartment(20, "B단지", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(10, "A단지", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(30, "개나리", "서울특별시 강남구 논현로 1", "역삼동", YEOKSAM)
        ));

        MatchResult result = matcher.match(road("개나리", "역삼로", "314", "0"));

        assertThat(result).isInstanceOf(Unmatched.class);
        Unmatched unmatched = (Unmatched) result;
        assertThat(unmatched.reasonCode()).isEqualTo(GapReasonCode.AMBIGUOUS_MATCH);
        assertThat(unmatched.candidateIds()).containsExactly(10L, 20L);
        assertThat(unmatched.matcherVersion()).isEqualTo(VERSION);
        assertThat(unmatched.detail()).contains("stage=ROAD_ADDRESS", "road=11680|역삼로|314|0");
    }

    @Test
    void 도로명_후보_여럿이고_같은_이름도_여럿이면_AMBIGUOUS다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(10, "개나리", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(20, "개나리 아파트", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));

        MatchResult result = matcher.match(road("개나리", "역삼로", "314", "0"));

        assertThat(result).isEqualTo(new Unmatched(
                GapReasonCode.AMBIGUOUS_MATCH, ((Unmatched) result).detail(), List.of(10L, 20L), VERSION
        ));
    }

    @Test
    void 후보_id는_오름차순으로_최대_5개만_담는다() {
        List<ApartmentRow> apartments = new ArrayList<>();
        for (long id = 7; id >= 1; id--) {
            apartments.add(apartment(id, "단지" + id, "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM));
        }

        Unmatched result = (Unmatched) matcher(apartments).match(road("없는이름", "역삼로", "314", "0"));

        assertThat(result.candidateIds()).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(result.detail()).contains("candidates=7");
    }

    @Test
    void 같은_도로명이_다른_시군구에_있으면_거래의_시군구_아파트에만_매칭한다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(1, "강남단지", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(2, "서초단지", "서울특별시 서초구 역삼로 314", "서초동", "1165010800")
        ));

        assertThat(matcher.match(road("무관", "역삼로", "314", "0")))
                .isEqualTo(new Matched(1, MatchMethod.ROAD_ADDRESS, VERSION));
        assertThat(matcher.match(trade("1165010800", "서초동", "무관", null, null, "역삼로", "314", "0")))
                .isEqualTo(new Matched(2, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 실제_사례_aptSeq를_공유하는_두_단지는_도로명으로_갈린다() {
        // 로컬 DB 관찰: 11500-49 거래가 등촌우성101동(화곡로68길 115)·102동(화곡로68길 103)에 걸려 있다.
        ApartmentMatcher matcher = matcher(List.of(
                apartment(101, "등촌우성101동", "서울특별시 강서구 화곡로68길 115", "화곡동", HWAGOK),
                apartment(102, "등촌우성102동", "서울특별시 강서구 화곡로68길 103", "화곡동", HWAGOK)
        ));

        MatchResult result = matcher.match(trade(HWAGOK, "화곡동", "등촌우성", "11500-49", "",
                "화곡로68길", "00103", "00000"));

        assertThat(result).isEqualTo(new Matched(102, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    // ---------------------------------------------------------------- 단지명

    @Test
    void 도로명이_없으면_법정동과_정규화_단지명으로_매칭한다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(3, "래미안대치팰리스(1단지)", "서울특별시 강남구 삼성로 51길 37", "대치동", DAECHI),
                apartment(4, "래미안대치팰리스(1단지)", "서울특별시 강남구 삼성로 1", "역삼동", YEOKSAM)
        ));

        assertThat(matcher.match(trade(DAECHI, "대치동", "래미안 대치팰리스 아파트", null, null, null, null, null)))
                .isEqualTo(new Matched(3, MatchMethod.NAME, VERSION));
    }

    @Test
    void 도로명_키에_후보가_없으면_단지명_단계로_넘어간다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(3, "개포자이", "서울특별시 강남구 개포로 1", "대치동", DAECHI)
        ));

        assertThat(matcher.match(trade(DAECHI, "대치동", "개포자이", null, null, "선릉로", "1", "0")))
                .isEqualTo(new Matched(3, MatchMethod.NAME, VERSION));
    }

    @Test
    void 지번_주소만_있는_아파트는_도로명_인덱스에_없고_단지명으로만_매칭된다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(8, "화곡푸르지오", "서울특별시 강서구 화곡동 123-4", "화곡동", HWAGOK)
        ));

        // 지번을 도로명 필드에 넣어도 도로명 키가 만들어지지 않으므로 NAME으로 매칭된다.
        assertThat(matcher.match(trade(HWAGOK, "화곡동", "화곡 푸르지오", null, null, "화곡동", "123", "4")))
                .isEqualTo(new Matched(8, MatchMethod.NAME, VERSION));
    }

    @Test
    void 같은_법정동에_정규화_이름이_같은_단지가_여럿이면_AMBIGUOUS다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(11, "현대1차", null, "압구정동", "1168011000"),
                apartment(12, "현대 1차 아파트", null, "압구정동", "1168011000")
        ));

        Unmatched result = (Unmatched) matcher.match(
                trade("1168011000", "압구정동", "현대1차", null, null, null, null, null)
        );

        assertThat(result.reasonCode()).isEqualTo(GapReasonCode.AMBIGUOUS_MATCH);
        assertThat(result.candidateIds()).containsExactly(11L, 12L);
        assertThat(result.detail()).contains("stage=NAME");
    }

    @Test
    void 동이름_접두를_떼면_완전일치가_되어_부분일치가_아니라_NAME이다() {
        // 매트릭스 "부분일치 단일"의 이름 쌍을 umdNm=역삼동으로 넣으면 정규화 8단계로 키가 같아진다.
        ApartmentMatcher matcher = matcher(List.of(
                apartment(21, "개나리푸르지오", null, "역삼동", YEOKSAM)
        ));

        assertThat(matcher.match(trade(YEOKSAM, "역삼동", "역삼개나리푸르지오", null, null, null, null, null)))
                .isEqualTo(new Matched(21, MatchMethod.NAME, VERSION));
    }

    @Test
    void 같은_법정동에서_포함_관계인_단지가_하나여도_부분일치는_확정하지_않고_REVIEW_REQUIRED다() {
        // S15P31F104-226 match-v2: 부분일치 후보는 1개여도 저장하지 않고 관리자 확인을 기다린다.
        ApartmentMatcher matcher = matcher(List.of(
                apartment(21, "개나리푸르지오", null, "도곡동", DOGOK),
                apartment(22, "타워팰리스", null, "도곡동", DOGOK),
                apartment(23, "역삼개나리푸르지오", null, "역삼동", YEOKSAM)
        ));

        Unmatched contained = (Unmatched) matcher.match(
                trade(DOGOK, "도곡동", "역삼개나리푸르지오", null, null, null, null, null));
        assertThat(contained.reasonCode()).isEqualTo(GapReasonCode.REVIEW_REQUIRED);
        assertThat(contained.candidateIds()).containsExactly(21L);
        assertThat(contained.matcherVersion()).isEqualTo("match-v2");
        // 반대 방향(아파트 이름이 거래 이름을 포함)도 부분일치 후보다.
        Unmatched containing = (Unmatched) matcher.match(trade(DOGOK, "도곡동", "타워", null, null, null, null, null));
        assertThat(containing.reasonCode()).isEqualTo(GapReasonCode.REVIEW_REQUIRED);
        assertThat(containing.candidateIds()).containsExactly(22L);
    }

    @Test
    void 부분일치_후보가_여럿이어도_REVIEW_REQUIRED이고_후보를_모두_남긴다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(32, "개나리래미안", null, "도곡동", DOGOK),
                apartment(31, "개나리푸르지오", null, "도곡동", DOGOK)
        ));

        Unmatched result = (Unmatched) matcher.match(trade(DOGOK, "도곡동", "개나리", null, null, null, null, null));

        assertThat(result.reasonCode()).isEqualTo(GapReasonCode.REVIEW_REQUIRED);
        assertThat(result.candidateIds()).containsExactly(31L, 32L);
        assertThat(result.detail()).contains("stage=NAME_PARTIAL", "candidates=2");
    }

    @Test
    void 정규화_이름이_1자면_부분일치를_비교하지_않는다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(41, "숲속마을", null, "도곡동", DOGOK),
                apartment(42, "숲", null, "도곡동", DOGOK)
        ));

        // 거래 쪽 1자: "숲"은 41을 포함 관계로 찾을 수 있지만 비교하지 않는다(정확 일치 42는 NAME 단계).
        assertThat(matcher.match(trade(DOGOK, "도곡동", "숲", null, null, null, null, null)))
                .isEqualTo(new Matched(42, MatchMethod.NAME, VERSION));
        // 아파트 쪽 1자: "숲"(42)은 "숲속" 거래와 포함 관계지만 비교하지 않는다. 41만 후보다(match-v2: 확정하지 않음).
        Unmatched partial = (Unmatched) matcher.match(trade(DOGOK, "도곡동", "숲속", null, null, null, null, null));
        assertThat(partial.reasonCode()).isEqualTo(GapReasonCode.REVIEW_REQUIRED);
        assertThat(partial.candidateIds()).containsExactly(41L);

        ApartmentMatcher onlyLong = matcher(List.of(apartment(41, "숲속마을", null, "도곡동", DOGOK)));
        Unmatched result = (Unmatched) onlyLong.match(trade(DOGOK, "도곡동", "숲", null, null, null, null, null));
        assertThat(result.reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 실패 사유

    @Test
    void 거래_법정동에_아파트가_없으면_APARTMENT_NOT_FOUND다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(1, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));

        MatchResult result = matcher.match(trade(DOGOK, "도곡동", "미등록단지", "11680-77", "", "논현로", "1", "0"));

        assertThat(result).isInstanceOf(Unmatched.class);
        Unmatched unmatched = (Unmatched) result;
        assertThat(unmatched.reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(unmatched.candidateIds()).isEmpty();
        assertThat(unmatched.matcherVersion()).isEqualTo(VERSION);
        assertThat(unmatched.detail()).contains(
                // 정규화 7단계에서 끝의 "단지"가 빠진다.
                "rule=11680-77|", "road=11680|논현로|1|0", "name=1168011800|미등록,","partial=1168011800|미등록]"
        );
    }

    @Test
    void 법정동에_아파트가_있어도_모든_단계가_실패하면_APARTMENT_NOT_FOUND다() {
        ApartmentMatcher matcher = matcher(List.of(
                apartment(1, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(2, "역삼푸르지오", "서울특별시 강남구 역삼로 316", "역삼동", YEOKSAM)
        ));

        Unmatched result = (Unmatched) matcher.match(road("아이파크", "역삼로", "999", "0"));

        assertThat(result.reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(result.candidateIds()).isEmpty();
    }

    @Test
    void 시군구_법정동_코드가_없거나_5자리_숫자가_아니면_INVALID_FIELD다() {
        // 수동 규칙이 있어도 필수 필드 검증이 먼저다.
        ApartmentMatcher matcher = matcher(
                List.of(apartment(1, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)),
                List.of(new MatchRuleRow("11680-1", "", 1))
        );

        for (String[] codes : new String[][]{
                {"11680", null}, {"11680", "1060"}, {null, "10100"}, {"1168A", "10100"}, {"11680", "101000"}, {" ", "10100"}
        }) {
            MatchResult result = matcher.match(new TradeMatchInput(
                    codes[0], codes[1], "역삼동", "역삼래미안", "11680-1", "", "역삼로", "314", "0"
            ));
            assertThat(result).isInstanceOf(Unmatched.class);
            assertThat(((Unmatched) result).reasonCode()).isEqualTo(GapReasonCode.INVALID_FIELD);
            assertThat(((Unmatched) result).candidateIds()).isEmpty();
        }
        // 앞뒤 공백은 허용한다.
        assertThat(matcher.match(new TradeMatchInput(
                " 11680 ", "10100 ", "역삼동", "x", null, null, "역삼로", "314", "0"
        ))).isEqualTo(new Matched(1, MatchMethod.ROAD_ADDRESS, VERSION));
    }

    @Test
    void 실패_상세는_1000자를_넘지_않는다() {
        String longName = "가".repeat(2_000);
        Unmatched result = (Unmatched) matcher(List.of()).match(
                trade(YEOKSAM, "역삼동", longName, null, null, null, null, null)
        );

        assertThat(result.detail()).hasSize(Unmatched.MAX_DETAIL_LENGTH);
    }

    // ---------------------------------------------------------------- 결정성·불변성·DB 조회

    @Test
    void 같은_입력과_같은_스냅샷이면_입력_순서와_관계없이_같은_결과다() {
        List<ApartmentRow> apartments = new ArrayList<>(List.of(
                apartment(3, "C", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(1, "A", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(2, "B", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));
        TradeMatchInput input = road("없음", "역삼로", "314", "0");
        MatchResult first = matcher(apartments).match(input);
        Collections.reverse(apartments);
        MatchResult second = matcher(apartments).match(input);

        assertThat(first).isEqualTo(second);
        assertThat(((Unmatched) first).candidateIds()).containsExactly(1L, 2L, 3L);
    }

    @Test
    void 스냅샷은_원본_목록이_바뀌어도_영향을_받지_않는다() {
        List<ApartmentRow> apartments = new ArrayList<>(List.of(
                apartment(1, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM)
        ));
        List<MatchRuleRow> rules = new ArrayList<>();
        ApartmentMatchSnapshot snapshot = ApartmentMatchSnapshot.of(apartments, rules);
        apartments.add(apartment(2, "역삼푸르지오", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM));
        rules.add(new MatchRuleRow("X", "", 2));

        ApartmentMatcher matcher = new ApartmentMatcher(snapshot);

        assertThat(matcher.match(road("무관", "역삼로", "314", "0")))
                .isEqualTo(new Matched(1, MatchMethod.ROAD_ADDRESS, VERSION));
        assertThat(snapshot.apartmentCount()).isEqualTo(1);
        assertThat(snapshot.ruleCount()).isZero();
        assertThatThrownBy(() -> snapshot.byRoadKey("11680|역삼로|314|0").add(null))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 스냅샷_생성_후_거래_10000건을_매칭해도_DB_조회는_생성_때의_3회뿐이다() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        doReturn(List.of(
                apartment(1, "역삼래미안", "서울특별시 강남구 역삼로 314", "역삼동", YEOKSAM),
                apartment(2, "개나리푸르지오", null, "도곡동", DOGOK)
        )).when(jdbcTemplate).query(eq(ApartmentMatchSnapshotLoader.APARTMENT_SQL), any(RowMapper.class));
        // 병합 흡수 별칭은 조회 1회(238).
        doReturn(List.of()).when(jdbcTemplate)
                .query(eq(ApartmentMatchSnapshotLoader.ABSORBED_ALIAS_SQL), any(RowMapper.class));
        // 지운 규칙도 같은 규칙 조회 1회로 읽는다(D2).
        doReturn(List.of(new MatchRuleRow("X", "", 2), new MatchRuleRow("Y", "", 1, true)))
                .when(jdbcTemplate).query(eq(ApartmentMatchSnapshotLoader.MATCH_RULE_SQL), any(RowMapper.class));

        ApartmentMatcher matcher = new ApartmentMatcher(new ApartmentMatchSnapshotLoader(jdbcTemplate).load());
        List<TradeMatchInput> inputs = List.of(
                road("무관", "역삼로", "314", "0"),
                trade(DOGOK, "도곡동", "역삼개나리푸르지오", null, null, null, null, null),
                trade(YEOKSAM, "역삼동", "없음", "X", "1", null, null, null),
                trade(YEOKSAM, "역삼동", "없음", null, null, null, null, null),
                trade(YEOKSAM, "역삼동", "없음", "Y", "", "역삼로", "314", "0")
        );
        for (int i = 0; i < 10_000; i++) {
            matcher.match(inputs.get(i % inputs.size()));
        }

        verify(jdbcTemplate, times(1)).query(eq(ApartmentMatchSnapshotLoader.APARTMENT_SQL), any(RowMapper.class));
        verify(jdbcTemplate, times(1))
                .query(eq(ApartmentMatchSnapshotLoader.ABSORBED_ALIAS_SQL), any(RowMapper.class));
        verify(jdbcTemplate, times(1)).query(eq(ApartmentMatchSnapshotLoader.MATCH_RULE_SQL), any(RowMapper.class));
        verifyNoMoreInteractions(jdbcTemplate);
    }

    @Test
    void 아파트_3381건_스냅샷으로_거래_200000건을_10초_안에_매칭한다() {
        Random random = new Random(159);
        int apartmentCount = 3_381;
        int dongCount = 400;
        List<ApartmentRow> apartments = new ArrayList<>(apartmentCount);
        for (int i = 1; i <= apartmentCount; i++) {
            String legalDong = "11" + String.format("%03d", i % 25) + String.format("%05d", i % dongCount);
            String address = i % 10 == 0 ? null : "서울특별시 테스트구 테스트로" + (i % 50) + "길 " + i;
            apartments.add(new ApartmentRow(
                    i, "테스트단지" + i + "차", address, "테스트동", legalDong, legalDong.substring(0, 5)
            ));
        }
        List<MatchRuleRow> rules = List.of(new MatchRuleRow("RULE", "", 1));
        ApartmentMatcher matcher = matcher(apartments, rules);

        List<TradeMatchInput> trades = new ArrayList<>(200_000);
        for (int n = 0; n < 200_000; n++) {
            ApartmentRow target = apartments.get(random.nextInt(apartmentCount));
            String sggCd = target.legalDongCode().substring(0, 5);
            String umdCd = target.legalDongCode().substring(5);
            int kind = n % 4;
            trades.add(switch (kind) {
                case 0 -> new TradeMatchInput(sggCd, umdCd, "테스트동", "x", null, null,
                        "테스트로" + (target.id() % 50) + "길", "000" + target.id(), "00000");
                case 1 -> new TradeMatchInput(sggCd, umdCd, "테스트동", target.name(), null, null, null, null, null);
                case 2 -> new TradeMatchInput(sggCd, umdCd, "테스트동", "없는단지" + n, "S" + n, "1", null, null, null);
                default -> new TradeMatchInput(sggCd, umdCd, "테스트동", "x", "RULE", "101", null, null, null);
            });
        }

        Map<MatchMethod, Integer> matched = new EnumMap<>(MatchMethod.class);
        long started = System.nanoTime();
        for (TradeMatchInput trade : trades) {
            if (matcher.match(trade) instanceof Matched result) {
                matched.merge(result.method(), 1, Integer::sum);
            }
        }
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

        assertThat(elapsedMillis).isLessThan(10_000);
        assertThat(matched.get(MatchMethod.MANUAL_RULE)).isEqualTo(50_000);
        assertThat(matched.get(MatchMethod.NAME)).isEqualTo(50_000);
    }

    // ---------------------------------------------------------------- 픽스처

    private static ApartmentMatcher matcher(List<ApartmentRow> apartments) {
        return matcher(apartments, List.of());
    }

    private static ApartmentMatcher matcher(List<ApartmentRow> apartments, List<MatchRuleRow> rules) {
        return new ApartmentMatcher(ApartmentMatchSnapshot.of(apartments, rules));
    }

    private static ApartmentRow apartment(long id, String name, String address, String dongName, String legalDong) {
        return new ApartmentRow(
                id, name, address, dongName, legalDong, legalDong == null ? null : legalDong.substring(0, 5)
        );
    }

    /** 역삼동(11680-10100) 거래, aptSeq 없음. */
    private static TradeMatchInput road(String aptNm, String roadNm, String bonbun, String bubun) {
        return trade(YEOKSAM, "역삼동", aptNm, null, null, roadNm, bonbun, bubun);
    }

    private static TradeMatchInput trade(
            String legalDong,
            String umdNm,
            String aptNm,
            String aptSeq,
            String aptDong,
            String roadNm,
            String bonbun,
            String bubun
    ) {
        return new TradeMatchInput(
                legalDong.substring(0, 5), legalDong.substring(5), umdNm, aptNm, aptSeq, aptDong,
                roadNm, bonbun, bubun
        );
    }
}
