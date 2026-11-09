package com.ssafy.ssabangpalbang.loan.domain.policy;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.MET;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.NOT_APPLICABLE;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.NOT_MET;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.REVIEW_REQUIRED;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.UNKNOWN_INPUT;
import static org.assertj.core.api.Assertions.assertThat;

class PolicyLoanEvaluatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 9);
    private static final int STALE_AFTER = 90;

    private final PolicyLoanEvaluator evaluator =
            new PolicyLoanEvaluator(PolicyLoanRuleCatalog.BOGEUMJARI, PolicyLoanRuleCatalog.DIDIMDOL);

    /** 두 상품의 공식 조건을 모두 충족하는 기본 입력(실거주, 35세 기혼 세대주, 무주택, 소득 5천만원). */
    private static Builder eligible() {
        return new Builder();
    }

    private ProductEvaluation bogeumjari(Builder b) {
        return evaluator.evaluate(b.build(), TODAY, STALE_AFTER).get(0);
    }

    private ProductEvaluation didimdol(Builder b) {
        return evaluator.evaluate(b.build(), TODAY, STALE_AFTER).get(1);
    }

    private static ConditionResult result(ProductEvaluation e, String key) {
        return e.conditions().stream().filter(c -> c.key().equals(key)).findFirst().orElseThrow().result();
    }

    @Test
    void 공식_조건을_모두_충족하면_참고_가능이고_상품_순서는_고정이다() {
        List<ProductEvaluation> results = evaluator.evaluate(eligible().build(), TODAY, STALE_AFTER);

        assertThat(results).extracting(ProductEvaluation::product)
                .containsExactly(PolicyLoanProduct.BOGEUMJARI, PolicyLoanProduct.DIDIMDOL);
        assertThat(results).extracting(ProductEvaluation::verdict)
                .containsOnly(ProductVerdict.REFERENCE_POSSIBLE);
    }

    @Test
    void 결과마다_규칙_기준일과_공식_출처와_기관_최종_심사_안내가_있다() {
        for (ProductEvaluation e : evaluator.evaluate(new Builder().empty().build(), TODAY, STALE_AFTER)) {
            assertThat(e.source().sourceCheckedOn()).isEqualTo(LocalDate.of(2026, 11, 9));
            assertThat(e.source().sourceUrl()).startsWith("https://www.");
            assertThat(e.source().sourceUrl()).containsAnyOf("hf.go.kr", "myhome.go.kr");
            assertThat(e.source().version()).isNotBlank();
            assertThat(e.finalReviewNotice()).contains("최종 심사와 승인은").contains("참고 정보");
            assertThat(e.institutionReviews()).isNotEmpty();
        }
    }

    @Test
    void 결과_문구에_승인이나_대출_가능을_단정하는_표현이_없다() {
        Stream.of(eligible(), new Builder().empty(), eligible().purpose(LoanPurpose.INVESTMENT))
                .flatMap(b -> evaluator.evaluate(b.build(), TODAY, STALE_AFTER).stream())
                .forEach(e -> {
                    List<String> texts = Stream.concat(
                            Stream.of(e.finalReviewNotice(), e.limitGuide().description()),
                            e.conditions().stream().flatMap(c -> Stream.of(c.label(), c.detail()))).toList();
                    assertThat(texts).noneMatch(t -> t.contains("승인됩니다") || t.contains("대출 가능합니다")
                            || t.contains("대출받을 수 있습니다") || t.contains("보장합니다") || t.contains("추천"));
                });
    }

    // ------------------------------------------------------------ 모르는 입력

    @Test
    void 입력이_없으면_적격으로_판정하지_않고_추가_확인_필요다() {
        for (ProductEvaluation e : evaluator.evaluate(new Builder().empty().build(), TODAY, STALE_AFTER)) {
            assertThat(e.verdict()).isEqualTo(ProductVerdict.NEEDS_CHECK);
            assertThat(e.conditions()).extracting(ConditionOutcome::result).doesNotContain(MET);
        }
    }

    @Test
    void 한_조건만_몰라도_참고_가능으로_판정하지_않는다() {
        ProductEvaluation b = bogeumjari(eligible().housePrice(null));
        ProductEvaluation d = didimdol(eligible().netAsset(null));

        assertThat(result(b, "HOUSE_PRICE")).isEqualTo(UNKNOWN_INPUT);
        assertThat(b.verdict()).isEqualTo(ProductVerdict.NEEDS_CHECK);
        assertThat(result(d, "NET_ASSET")).isEqualTo(UNKNOWN_INPUT);
        assertThat(d.verdict()).isEqualTo(ProductVerdict.NEEDS_CHECK);
    }

    // ------------------------------------------------------------ 목적 불일치

    @Test
    void 투자_목적이면_두_상품_모두_실거주_요건_불충족으로_조건_불충족이다() {
        for (ProductEvaluation e : evaluator.evaluate(eligible().purpose(LoanPurpose.INVESTMENT).build(), TODAY, STALE_AFTER)) {
            assertThat(result(e, "PURPOSE")).isEqualTo(NOT_MET);
            assertThat(e.verdict()).isEqualTo(ProductVerdict.CONDITIONS_NOT_MET);
        }
    }

    // ------------------------------------------------------------ 보금자리론 경계

    @Test
    void 보금자리론_주택가격은_6억원까지_충족이고_1원만_넘어도_불충족이다() {
        assertThat(result(bogeumjari(eligible().housePrice(600_000_000L)), "HOUSE_PRICE")).isEqualTo(MET);
        assertThat(result(bogeumjari(eligible().housePrice(600_000_001L)), "HOUSE_PRICE")).isEqualTo(NOT_MET);
    }

    @Test
    void 보금자리론은_이번_주택_제외_1주택까지_가능하고_2주택은_불충족이다() {
        assertThat(result(bogeumjari(eligible().homes(0)), "OTHER_HOMES")).isEqualTo(MET);
        assertThat(result(bogeumjari(eligible().homes(2)), "OTHER_HOMES")).isEqualTo(NOT_MET);
    }

    @Test
    void 보금자리론_이번_주택_외_1주택은_일시적_2주택_처분_조건이_있어_기관_확인이다() {
        ProductEvaluation e = bogeumjari(eligible().homes(1));
        ConditionOutcome homes = e.conditions().stream().filter(c -> c.key().equals("OTHER_HOMES")).findFirst().orElseThrow();

        assertThat(homes.result()).isEqualTo(REVIEW_REQUIRED);
        assertThat(homes.detail()).contains("일시적 2주택").contains("3년 이내 처분");
        assertThat(e.verdict()).isEqualTo(ProductVerdict.NEEDS_CHECK);
        assertThat(e.institutionReviews()).anyMatch(r -> r.contains("일시적 2주택") && r.contains("3년"));
    }

    @Test
    void 보금자리론_신혼부부가_자녀_수를_모르고_소득이_8천5백만원_초과_1억원_이하면_모름이다() {
        assertThat(result(bogeumjari(eligible().newlywed(true).children(null).income(85_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(bogeumjari(eligible().newlywed(true).children(null).income(85_000_001L)), "INCOME"))
                .isEqualTo(UNKNOWN_INPUT);
        assertThat(result(bogeumjari(eligible().newlywed(true).children(null).income(100_000_000L)), "INCOME"))
                .isEqualTo(UNKNOWN_INPUT);
    }

    @Test
    void 보금자리론_비신혼이_자녀_수를_모르면_1억원까지는_모름이고_넘으면_불충족이다() {
        assertThat(result(bogeumjari(eligible().newlywed(false).children(null).income(80_000_000L)), "INCOME"))
                .isEqualTo(UNKNOWN_INPUT);
        assertThat(result(bogeumjari(eligible().newlywed(false).children(null).income(100_000_001L)), "INCOME"))
                .isEqualTo(NOT_MET);
    }

    @Test
    void 보금자리론_성년_경계는_만_19세다() {
        assertThat(result(bogeumjari(eligible().age(19)), "ADULT")).isEqualTo(MET);
        assertThat(result(bogeumjari(eligible().age(18)), "ADULT")).isEqualTo(NOT_MET);
    }

    @Test
    void 보금자리론_기본_소득은_7천만원까지_충족이다() {
        assertThat(result(bogeumjari(eligible().newlywed(false).income(70_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(bogeumjari(eligible().newlywed(false).children(0).income(70_000_001L)), "INCOME"))
                .isEqualTo(NOT_MET);
    }

    @Test
    void 보금자리론_신혼부부는_자녀_수별_소득_상한_표를_따른다() {
        assertThat(result(bogeumjari(eligible().newlywed(true).children(0).income(85_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(bogeumjari(eligible().newlywed(true).children(0).income(85_000_001L).borrowerIncome(80_000_000L)),
                "INCOME")).isEqualTo(NOT_MET);
        assertThat(result(bogeumjari(eligible().newlywed(true).children(1).income(90_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(bogeumjari(eligible().newlywed(true).children(3).income(100_000_000L)), "INCOME")).isEqualTo(MET);
    }

    @Test
    void 보금자리론_신혼가구는_합산_소득이_넘어도_채무자_본인_7천만원_이하면_소득특례로_충족이다() {
        ProductEvaluation e = bogeumjari(eligible().newlywed(true).children(0).income(150_000_000L)
                .borrowerIncome(70_000_000L));
        assertThat(result(e, "INCOME")).isEqualTo(MET);

        ProductEvaluation unknown = bogeumjari(eligible().newlywed(true).children(0).income(150_000_000L));
        assertThat(result(unknown, "INCOME")).isEqualTo(UNKNOWN_INPUT);
    }

    @Test
    void 보금자리론_신혼이_아닌_자녀_가구의_완화_소득_기준은_기관_확인으로_둔다() {
        assertThat(result(bogeumjari(eligible().newlywed(false).children(1).income(90_000_000L)), "INCOME"))
                .isEqualTo(REVIEW_REQUIRED);
        assertThat(result(bogeumjari(eligible().newlywed(false).children(1).income(90_000_001L)), "INCOME"))
                .isEqualTo(NOT_MET);
        assertThat(result(bogeumjari(eligible().newlywed(false).children(2).income(100_000_000L)), "INCOME"))
                .isEqualTo(REVIEW_REQUIRED);
    }

    // ------------------------------------------------------------ 디딤돌 경계

    @Test
    void 디딤돌_소득은_6천만원_생애최초_7천만원_신혼_8천5백만원까지다() {
        Builder base = eligible().newlywed(false).firstTime(false).children(0);
        assertThat(result(didimdol(base.copy().income(60_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(didimdol(base.copy().income(60_000_001L)), "INCOME")).isEqualTo(NOT_MET);
        assertThat(result(didimdol(base.copy().firstTime(true).income(70_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(didimdol(base.copy().children(2).income(70_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(didimdol(base.copy().firstTime(true).income(70_000_001L)), "INCOME")).isEqualTo(NOT_MET);
        assertThat(result(didimdol(base.copy().newlywed(true).income(85_000_000L)), "INCOME")).isEqualTo(MET);
        assertThat(result(didimdol(base.copy().newlywed(true).income(85_000_001L)), "INCOME")).isEqualTo(NOT_MET);
    }

    @Test
    void 디딤돌_소득_완화_구분을_모르면_적격으로_보지_않는다() {
        ProductEvaluation e = didimdol(eligible().newlywed(null).firstTime(null).children(null).income(65_000_000L));
        assertThat(result(e, "INCOME")).isEqualTo(UNKNOWN_INPUT);
    }

    @Test
    void 디딤돌_순자산은_5억1천1백만원까지_충족이다() {
        assertThat(result(didimdol(eligible().netAsset(511_000_000L)), "NET_ASSET")).isEqualTo(MET);
        assertThat(result(didimdol(eligible().netAsset(511_000_001L)), "NET_ASSET")).isEqualTo(NOT_MET);
    }

    @Test
    void 디딤돌은_세대원_전원_무주택이어야_한다() {
        assertThat(result(didimdol(eligible().homes(0)), "NO_HOME")).isEqualTo(MET);
        assertThat(result(didimdol(eligible().homes(1)), "NO_HOME")).isEqualTo(NOT_MET);
    }

    @Test
    void 디딤돌_전용면적은_85제곱미터_읍면은_100제곱미터까지다() {
        assertThat(result(didimdol(eligible().area("85")), "HOUSE_AREA")).isEqualTo(MET);
        assertThat(result(didimdol(eligible().area("85.01").region(RegionType.METROPOLITAN)), "HOUSE_AREA")).isEqualTo(NOT_MET);
        assertThat(result(didimdol(eligible().area("100").region(RegionType.NON_METRO_EUP_MYEON)), "HOUSE_AREA")).isEqualTo(MET);
        assertThat(result(didimdol(eligible().area("100.01").region(RegionType.NON_METRO_EUP_MYEON)), "HOUSE_AREA")).isEqualTo(NOT_MET);
        assertThat(result(didimdol(eligible().area("90").region(null)), "HOUSE_AREA")).isEqualTo(UNKNOWN_INPUT);
    }

    @Test
    void 디딤돌_평가액은_5억원_신혼_2자녀_이상은_6억원까지다() {
        assertThat(result(didimdol(eligible().housePrice(500_000_000L)), "HOUSE_PRICE")).isEqualTo(MET);
        assertThat(result(didimdol(eligible().newlywed(false).children(1).housePrice(500_000_001L)), "HOUSE_PRICE"))
                .isEqualTo(NOT_MET);
        assertThat(result(didimdol(eligible().newlywed(true).housePrice(600_000_000L)), "HOUSE_PRICE")).isEqualTo(MET);
        assertThat(result(didimdol(eligible().newlywed(false).children(2).housePrice(600_000_000L)), "HOUSE_PRICE")).isEqualTo(MET);
        assertThat(result(didimdol(eligible().newlywed(true).housePrice(600_000_001L)), "HOUSE_PRICE")).isEqualTo(NOT_MET);
    }

    @Test
    void 만_30세_이상_미혼_단독세대주는_60제곱미터_3억원_기준을_쓴다() {
        Builder single = eligible().single(true).newlywed(false).age(30);
        assertThat(result(didimdol(single.copy().area("60").housePrice(300_000_000L)), "HOUSE_AREA")).isEqualTo(MET);
        assertThat(result(didimdol(single.copy().area("60.01").region(RegionType.METROPOLITAN)), "HOUSE_AREA")).isEqualTo(NOT_MET);
        assertThat(result(didimdol(single.copy().housePrice(300_000_001L)), "HOUSE_PRICE")).isEqualTo(NOT_MET);
        assertThat(result(didimdol(single.copy()), "YOUNG_SINGLE_HOUSEHOLD")).isEqualTo(NOT_APPLICABLE);
    }

    @Test
    void 만_30세_이상_미혼_단독세대주는_읍면_지역에서_70제곱미터까지다() {
        Builder single = eligible().single(true).newlywed(false).age(31).region(RegionType.NON_METRO_EUP_MYEON);
        assertThat(result(didimdol(single.copy().area("70")), "HOUSE_AREA")).isEqualTo(MET);
        assertThat(result(didimdol(single.copy().area("70.01")), "HOUSE_AREA")).isEqualTo(NOT_MET);
    }

    @Test
    void 미혼_단독세대주_여부를_모르면_두_기준_결과가_다를_때_확정하지_않는다() {
        ProductEvaluation e = didimdol(eligible().single(null).area("70").housePrice(400_000_000L));
        assertThat(result(e, "HOUSE_AREA")).isEqualTo(UNKNOWN_INPUT);
        assertThat(result(e, "HOUSE_PRICE")).isEqualTo(UNKNOWN_INPUT);

        ProductEvaluation small = didimdol(eligible().single(null).area("59").housePrice(290_000_000L));
        assertThat(result(small, "HOUSE_AREA")).isEqualTo(MET);
        assertThat(result(small, "HOUSE_PRICE")).isEqualTo(MET);
    }

    @Test
    void 만_30세_미만_단독세대주는_예외가_있어_기관_확인이다() {
        ProductEvaluation e = didimdol(eligible().single(true).age(29));
        assertThat(result(e, "YOUNG_SINGLE_HOUSEHOLD")).isEqualTo(REVIEW_REQUIRED);
        assertThat(e.verdict()).isEqualTo(ProductVerdict.NEEDS_CHECK);
    }

    @Test
    void 세대주가_아니면_간주_예외가_있어_기관_확인이고_미성년은_불충족이다() {
        assertThat(result(didimdol(eligible().householder(false)), "HOUSEHOLDER")).isEqualTo(REVIEW_REQUIRED);
        assertThat(result(didimdol(eligible().age(18)), "HOUSEHOLDER")).isEqualTo(NOT_MET);
    }

    // ------------------------------------------------------------ 정책 개정 전후

    @Test
    void 디딤돌_한도는_2025년_6월_27일_이전_계약이면_이전_기준을_쓴다() {
        LimitGuide before = didimdol(eligible().contract(LocalDate.of(2025, 6, 27))).limitGuide();
        LimitGuide after = didimdol(eligible().contract(LocalDate.of(2025, 6, 28))).limitGuide();

        assertThat(before.ruleVersion()).isEqualTo("didimdol-limit-before-20250628");
        assertThat(before.maxAmountWon()).isEqualTo(250_000_000L);
        assertThat(after.ruleVersion()).isEqualTo("didimdol-limit-from-20250628");
        assertThat(after.maxAmountWon()).isEqualTo(200_000_000L);
    }

    @Test
    void 개정_전후_한도는_구분별로_다르다() {
        Builder newlywed = eligible().newlywed(true);
        assertThat(didimdol(newlywed.copy().contract(LocalDate.of(2025, 1, 10))).limitGuide().maxAmountWon())
                .isEqualTo(400_000_000L);
        assertThat(didimdol(newlywed.copy().contract(LocalDate.of(2026, 1, 10))).limitGuide().maxAmountWon())
                .isEqualTo(320_000_000L);
        Builder firstTime = eligible().firstTime(true);
        assertThat(didimdol(firstTime.copy().contract(LocalDate.of(2025, 1, 10))).limitGuide().maxAmountWon())
                .isEqualTo(300_000_000L);
        assertThat(didimdol(firstTime.copy().contract(LocalDate.of(2026, 1, 10))).limitGuide().maxAmountWon())
                .isEqualTo(240_000_000L);
    }

    @Test
    void 이자녀_가구는_신혼이_아니어도_신혼_2자녀_한도_구분을_쓴다() {
        Builder twoChildren = eligible().newlywed(false).firstTime(false).children(2);
        assertThat(didimdol(twoChildren.copy().contract(LocalDate.of(2025, 6, 27))).limitGuide().maxAmountWon())
                .isEqualTo(400_000_000L);
        assertThat(didimdol(twoChildren.copy().contract(LocalDate.of(2025, 6, 28))).limitGuide().maxAmountWon())
                .isEqualTo(320_000_000L);
    }

    @Test
    void 미혼_단독세대주_여부를_모르면_호당_한도가_달라질_수_있어_한도_숫자를_주지_않는다() {
        LimitGuide guide = didimdol(eligible().single(null)).limitGuide();
        assertThat(guide.available()).isTrue();
        assertThat(guide.maxAmountWon()).isNull();

        LimitGuide single = didimdol(eligible().single(true).age(31)).limitGuide();
        assertThat(single.maxAmountWon()).isNull();
        assertThat(single.description()).contains("호당 1.5억원");
    }

    @Test
    void 계약일_없음_안내의_개정_경계일은_규칙표_버전에서_만든다() {
        LimitGuide guide = didimdol(eligible().contract(null)).limitGuide();
        LocalDate boundary = PolicyLoanRuleCatalog.DIDIMDOL.limitVersions().get(0).contractedTo();

        assertThat(guide.description()).contains(boundary + " 이전 계약은 이전 기준");
        assertThat(PolicyLoanEvaluator.boundaryText(PolicyLoanRuleCatalog.DIDIMDOL))
                .isEqualTo("2025-06-27 이전 계약은 이전 기준");
    }

    @Test
    void 이전_한도_버전도_규칙표에_보관된다() {
        assertThat(PolicyLoanRuleCatalog.DIDIMDOL.limitVersions()).hasSize(2);
    }

    @Test
    void 계약일을_모르면_한도_안내를_숫자로_주지_않는다() {
        LimitGuide guide = didimdol(eligible().contract(null)).limitGuide();
        assertThat(guide.available()).isFalse();
        assertThat(guide.reason()).isEqualTo(LimitGuide.CONTRACT_DATE_REQUIRED);
        assertThat(guide.maxAmountWon()).isNull();
    }

    @Test
    void 한도_안내는_구분을_모르면_숫자를_주지_않는다() {
        LimitGuide guide = didimdol(eligible().newlywed(null)).limitGuide();
        assertThat(guide.available()).isTrue();
        assertThat(guide.maxAmountWon()).isNull();
        assertThat(guide.description()).contains("2억원").contains("2.4억원").contains("3.2억원");
    }

    // ------------------------------------------------------------ 오래된 규칙

    @Test
    void 규칙_확인일이_기준_기간을_넘으면_오래됨으로_표시하고_참고_가능으로_보지_않는다() {
        LocalDate later = LocalDate.of(2026, 11, 9).plusDays(STALE_AFTER + 1);
        for (ProductEvaluation e : evaluator.evaluate(eligible().build(), later, STALE_AFTER)) {
            assertThat(e.ruleStale()).isTrue();
            assertThat(e.verdict()).isEqualTo(ProductVerdict.NEEDS_CHECK);
        }
        LocalDate boundary = LocalDate.of(2026, 11, 9).plusDays(STALE_AFTER);
        assertThat(evaluator.evaluate(eligible().build(), boundary, STALE_AFTER))
                .extracting(ProductEvaluation::ruleStale).containsOnly(false);
    }

    @Test
    void 규칙이_오래되면_불충족_조건이_있어도_최신처럼_보이지_않게_추가_확인_필요다() {
        LocalDate later = LocalDate.of(2026, 11, 9).plusDays(STALE_AFTER + 1);
        for (ProductEvaluation e : evaluator.evaluate(eligible().purpose(LoanPurpose.INVESTMENT).build(), later, STALE_AFTER)) {
            assertThat(result(e, "PURPOSE")).isEqualTo(NOT_MET);
            assertThat(e.ruleStale()).isTrue();
            assertThat(e.verdict()).isEqualTo(ProductVerdict.NEEDS_CHECK);
        }
    }

    @Test
    void 입력은_문자열로_노출되지_않는다() {
        assertThat(eligible().build().toString()).doesNotContain("50000000").contains("redacted");
    }

    @Test
    void 금액_문구는_공식_표기와_같다() {
        assertThat(PolicyLoanEvaluator.won(60_000_000L)).isEqualTo("6천만원");
        assertThat(PolicyLoanEvaluator.won(85_000_000L)).isEqualTo("8.5천만원");
        assertThat(PolicyLoanEvaluator.won(511_000_000L)).isEqualTo("5.11억원");
        assertThat(PolicyLoanEvaluator.won(600_000_000L)).isEqualTo("6억원");
    }

    /** 테스트 입력 빌더. 기본값은 두 상품 조건을 모두 충족한다. */
    private static final class Builder {
        LoanPurpose purpose = LoanPurpose.OWNER_OCCUPANCY;
        Integer age = 35;
        Boolean householder = true;
        Boolean single = false;
        Boolean newlywed = false;
        Boolean firstTime = false;
        Integer children = 0;
        Long income = 50_000_000L;
        Long borrowerIncome = null;
        Long netAsset = 300_000_000L;
        Integer homes = 0;
        Long housePrice = 400_000_000L;
        BigDecimal area = new BigDecimal("59.9");
        RegionType region = RegionType.METROPOLITAN;
        LocalDate contract = LocalDate.of(2026, 10, 1);

        Builder empty() {
            purpose = null; age = null; householder = null; single = null; newlywed = null; firstTime = null;
            children = null; income = null; netAsset = null; homes = null; housePrice = null; area = null;
            region = null; contract = null;
            return this;
        }

        Builder copy() {
            Builder b = new Builder();
            b.purpose = purpose; b.age = age; b.householder = householder; b.single = single; b.newlywed = newlywed;
            b.firstTime = firstTime; b.children = children; b.income = income; b.borrowerIncome = borrowerIncome;
            b.netAsset = netAsset; b.homes = homes; b.housePrice = housePrice; b.area = area; b.region = region;
            b.contract = contract;
            return b;
        }

        Builder purpose(LoanPurpose v) { purpose = v; return this; }
        Builder age(Integer v) { age = v; return this; }
        Builder householder(Boolean v) { householder = v; return this; }
        Builder single(Boolean v) { single = v; return this; }
        Builder newlywed(Boolean v) { newlywed = v; return this; }
        Builder firstTime(Boolean v) { firstTime = v; return this; }
        Builder children(Integer v) { children = v; return this; }
        Builder income(Long v) { income = v; return this; }
        Builder borrowerIncome(Long v) { borrowerIncome = v; return this; }
        Builder netAsset(Long v) { netAsset = v; return this; }
        Builder homes(Integer v) { homes = v; return this; }
        Builder housePrice(Long v) { housePrice = v; return this; }
        Builder area(String v) { area = new BigDecimal(v); return this; }
        Builder region(RegionType v) { region = v; return this; }
        Builder contract(LocalDate v) { contract = v; return this; }

        PolicyLoanApplicant build() {
            return new PolicyLoanApplicant(purpose, age, householder, single, newlywed, firstTime, children, income,
                    borrowerIncome, netAsset, homes, housePrice, area, region, contract);
        }
    }
}
