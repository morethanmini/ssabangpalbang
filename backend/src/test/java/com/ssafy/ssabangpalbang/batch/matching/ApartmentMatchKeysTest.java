package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchKeys.Keys;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-227 후속: 관리자 화면 기준 값 키가 매처가 실제로 시도한 키({@code reason_detail}의 {@code keys=[..]})·스냅샷 인덱스 키와
 * 같은지 확인한다. 값은 모두 가짜다.
 */
class ApartmentMatchKeysTest {

    private static final ApartmentMatcher EMPTY = new ApartmentMatcher(ApartmentMatchSnapshot.of(List.of(), List.of()));

    @Test
    void 거래_키는_빈_스냅샷_매처가_남긴_road와_name_키와_같다() {
        TradeMatchInput input = trade("11680", "10100", "역삼동", "상지리츠빌", "언주로", "00320", "00000");

        MatchResult.Unmatched unmatched = (MatchResult.Unmatched) EMPTY.match(input);
        Keys keys = ApartmentMatchKeys.trade(input);

        assertThat(unmatched.reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(keys).isEqualTo(new Keys("11680|언주로|320|0", "1168010100", "상지리츠빌"));
        assertThat(triedKeys(unmatched.detail()))
                .contains("road=" + keys.roadKey(), "name=" + keys.legalDongCode() + "|" + keys.nameKey());
    }

    @Test
    void 여러_원문에서_거래_키는_매처가_시도한_키와_항상_같다() {
        List<TradeMatchInput> inputs = List.of(
                trade("11680", "11000", "압구정동", "한양3", "압구정로", "00321", "00000"),
                trade("11680", "10300", "개포동", "개포자이르네", "언주로7길", "00006", "00000"),
                trade("11650", "10800", "서초동", "서초 (101동~105동)", " 서초 대로 ", " 00034 ", "00002"),
                trade("11680", "10600", "대치동", "대치동은마아파트", null, null, null)
        );
        for (TradeMatchInput input : inputs) {
            MatchResult.Unmatched unmatched = (MatchResult.Unmatched) EMPTY.match(input);
            Keys keys = ApartmentMatchKeys.trade(input);
            List<String> tried = triedKeys(unmatched.detail());

            assertThat(tried.stream().filter(key -> key.startsWith("road=")).map(key -> key.substring(5)).toList())
                    .as(input.aptNm()).isEqualTo(keys.roadKey() == null ? List.of() : List.of(keys.roadKey()));
            assertThat(tried.stream().filter(key -> key.startsWith("name=")).map(key -> key.substring(5)).toList())
                    .as(input.aptNm())
                    .isEqualTo(keys.nameKey() == null ? List.of() : List.of(keys.legalDongCode() + "|" + keys.nameKey()));
        }
    }

    @Test
    void 시군구_법정동_코드가_5자리_숫자가_아니면_세_키_모두_null이고_매처는_INVALID_FIELD다() {
        TradeMatchInput input = trade("1168", "10100", "역삼동", "상지리츠빌", "언주로", "00320", "00000");

        assertThat(ApartmentMatchKeys.trade(input)).isEqualTo(new Keys(null, null, null));
        assertThat(((MatchResult.Unmatched) EMPTY.match(input)).reasonCode()).isEqualTo(GapReasonCode.INVALID_FIELD);
    }

    @Test
    void 아파트_키는_스냅샷_인덱스와_같은_조합이다() {
        Keys keys = ApartmentMatchKeys.apartment(
                "압구정한양3단지", "서울특별시 강남구 압구정로 401", "압구정동", "1168011000", "11680"
        );

        assertThat(keys).isEqualTo(new Keys("11680|압구정로|401|0", "1168011000", "한양3"));
    }

    @Test
    void 아파트_주소가_도로명이_아니거나_시군구가_없으면_도로명_키는_null이다() {
        assertThat(ApartmentMatchKeys.apartment("은마", "서울특별시 강남구 대치동 316", "대치동", "1168010600", "11680")
                .roadKey()).isNull();
        assertThat(ApartmentMatchKeys.apartment("은마", "서울특별시 강남구 삼성로 212", "대치동", " ", " ")).isEqualTo(
                new Keys(null, null, "은마")
        );
    }

    @Test
    void 거래_키와_아파트_키가_같으면_매처도_그_단계로_연결한다() {
        ApartmentRow apartment = new ApartmentRow(
                159, "압구정한양3단지", "서울특별시 강남구 압구정로 401", "압구정동", "1168011000", "11680"
        );
        ApartmentMatcher matcher = new ApartmentMatcher(ApartmentMatchSnapshot.of(List.of(apartment), List.of()));
        Keys apartmentKeys = ApartmentMatchKeys.apartment(
                apartment.name(), apartment.address(), apartment.dongName(), apartment.legalDongCode(),
                apartment.districtCode()
        );

        TradeMatchInput sameRoad = trade("11680", "11000", "압구정동", "다른이름", "압구정로", "00401", "00000");
        TradeMatchInput sameName = trade("11680", "11000", "압구정동", "한양3", "압구정로", "00321", "00000");

        assertThat(ApartmentMatchKeys.trade(sameRoad).roadKey()).isEqualTo(apartmentKeys.roadKey());
        assertThat(matcher.match(sameRoad)).isEqualTo(
                new MatchResult.Matched(159, MatchMethod.ROAD_ADDRESS, ApartmentMatcher.MATCHER_VERSION)
        );
        Keys nameKeys = ApartmentMatchKeys.trade(sameName);
        assertThat(nameKeys.roadKey()).isNotEqualTo(apartmentKeys.roadKey());
        assertThat(nameKeys.legalDongCode()).isEqualTo(apartmentKeys.legalDongCode());
        assertThat(nameKeys.nameKey()).isEqualTo(apartmentKeys.nameKey());
        assertThat(matcher.match(sameName)).isEqualTo(
                new MatchResult.Matched(159, MatchMethod.NAME, ApartmentMatcher.MATCHER_VERSION)
        );
    }

    @Test
    void 이름_후보_조회는_법정동과_정규화_단지명이_같은_아파트_id를_중복_없이_준다() {
        ApartmentMatchSnapshot snapshot = ApartmentMatchSnapshot.of(
                List.of(
                        new ApartmentRow(3, "압구정한양3단지", null, "압구정동", "1168011000", "11680"),
                        new ApartmentRow(1, "한양3차", null, "압구정동", "1168011000", "11680"),
                        new ApartmentRow(2, "한양4", null, "압구정동", "1168011000", "11680")
                ),
                List.of(new ApartmentRow(3, "한양 3단지", null, "압구정동", "1168011000", "11680")),
                List.of()
        );

        assertThat(snapshot.nameCandidateIds("1168011000", "한양3")).containsExactly(1L, 3L);
        assertThat(snapshot.nameCandidateIds(" 1168011000 ", "한양4")).containsExactly(2L);
        assertThat(snapshot.nameCandidateIds("1168011000", "")).isEmpty();
        assertThat(snapshot.nameCandidateIds(null, "한양3")).isEmpty();
    }

    private static List<String> triedKeys(String detail) {
        int start = detail.lastIndexOf("keys=[");
        int end = detail.indexOf(']', start);
        String keys = detail.substring(start + "keys=[".length(), end);
        return keys.isBlank() ? List.of() : Arrays.stream(keys.split(", ")).map(String::trim).toList();
    }

    private static TradeMatchInput trade(
            String sggCd,
            String umdCd,
            String umdNm,
            String aptNm,
            String roadNm,
            String bonbun,
            String bubun
    ) {
        return new TradeMatchInput(sggCd, umdCd, umdNm, aptNm, "11680-499", "", roadNm, bonbun, bubun);
    }
}
