package com.ssafy.ssabangpalbang.loan.domain.policy;

import com.ssafy.ssabangpalbang.loan.domain.policy.DidimdolRules.HouseCaps;
import com.ssafy.ssabangpalbang.loan.domain.policy.DidimdolRules.LimitVersion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.MET;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.NOT_APPLICABLE;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.NOT_MET;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.REVIEW_REQUIRED;
import static com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult.UNKNOWN_INPUT;

/**
 * 규칙표와 사용자 입력을 비교해 조건별 결과를 낸다. 순수 계산이며 저장·로그·외부 호출이 없다.
 *
 * <p>원칙: 모르는 입력은 적격으로 보지 않는다(UNKNOWN_INPUT). 공식 예외나 해석이 갈리는 경우는
 * 기관 확인(REVIEW_REQUIRED)으로 둔다. 경계값은 공식 문구("이하")대로 포함한다.
 * 결과 문구에 입력 값을 넣지 않는다.</p>
 */
public class PolicyLoanEvaluator {

    private final BogeumjariRules bogeumjari;
    private final DidimdolRules didimdol;

    public PolicyLoanEvaluator(BogeumjariRules bogeumjari, DidimdolRules didimdol) {
        this.bogeumjari = bogeumjari;
        this.didimdol = didimdol;
    }

    public List<ProductEvaluation> evaluate(PolicyLoanApplicant applicant, LocalDate today, int staleAfterDays) {
        return List.of(
                evaluateBogeumjari(applicant, today, staleAfterDays),
                evaluateDidimdol(applicant, today, staleAfterDays));
    }

    // ---------------------------------------------------------------- 보금자리론

    private ProductEvaluation evaluateBogeumjari(PolicyLoanApplicant a, LocalDate today, int staleAfterDays) {
        BogeumjariRules r = bogeumjari;
        List<ConditionOutcome> conditions = new ArrayList<>();
        conditions.add(purpose("실거주용 주택(수도권·규제지역은 대출 실행 후 6개월 이내 전입)", a.purpose()));
        conditions.add(atLeast("ADULT", "민법상 성년(만 " + r.adultAge() + "세 이상)", a.age(), r.adultAge()));
        conditions.add(atMost("HOUSE_PRICE", "담보주택 가격 " + won(r.maxHousePriceWon()) + " 이하",
                a.housePriceWon(), r.maxHousePriceWon()));
        conditions.add(bogeumjariOtherHomes(a, r));
        conditions.add(bogeumjariIncome(a, r));
        return product(PolicyLoanProduct.BOGEUMJARI, r.source(), conditions,
                new LimitGuide(true, null, r.source().version(), null, r.limitDescription()),
                r.institutionReviews(), r.finalReviewNotice(), today, staleAfterDays);
    }

    /**
     * 본건 제외 무주택은 충족. 본건 제외 1주택은 공식 요건 안이지만 대체취득 일시적 2주택(구입용도, 기존주택 처분 조건)
     * 여부를 기관이 확인하므로 REVIEW_REQUIRED로 둔다.
     */
    private ConditionOutcome bogeumjariOtherHomes(PolicyLoanApplicant a, BogeumjariRules r) {
        String key = "OTHER_HOMES";
        String label = "이번 주택 제외 부부 보유 주택 " + r.maxOtherHomes() + "채 이하(무주택 또는 1주택)";
        Integer homes = a.ownedHomeCount();
        if (homes == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "보유 주택 수를 입력하면 확인할 수 있습니다.");
        }
        if (homes == 0) {
            return new ConditionOutcome(key, label, MET, "이번 주택 외 보유 주택이 없습니다.");
        }
        if (homes <= r.maxOtherHomes()) {
            return new ConditionOutcome(key, label, REVIEW_REQUIRED, r.temporaryTwoHomesNotice());
        }
        return new ConditionOutcome(key, label, NOT_MET, "보유 주택 수 기준을 넘습니다.");
    }

    private ConditionOutcome bogeumjariIncome(PolicyLoanApplicant a, BogeumjariRules r) {
        String key = "INCOME";
        String label = "부부 합산(미혼은 본인) 연소득 " + won(r.baseIncomeCapWon()) + " 이하"
                + "(신혼부부 " + won(r.newlywedIncomeCap(0)) + "·1자녀 " + won(r.newlywedIncomeCap(1))
                + "·2자녀 이상 " + won(r.newlywedIncomeCap(2)) + ")";
        Long income = a.householdIncomeWon();
        if (income == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "연소득을 입력하면 확인할 수 있습니다.");
        }
        if (income <= r.baseIncomeCapWon()) {
            return new ConditionOutcome(key, label, MET, "기본 소득 기준 이내입니다.");
        }
        if (a.newlywed() == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "신혼부부 여부에 따라 소득 기준이 달라집니다.");
        }
        if (a.newlywed()) {
            if (a.borrowerIncomeWon() != null && a.borrowerIncomeWon() <= r.newlywedBorrowerIncomeCapWon()) {
                return new ConditionOutcome(key, label, MET,
                        "신혼가구 소득특례: 채무자 본인 연소득이 " + won(r.newlywedBorrowerIncomeCapWon()) + " 이하입니다.");
            }
            int children = a.minorChildren() == null ? 0 : a.minorChildren();
            if (income <= r.newlywedIncomeCap(children)) {
                return new ConditionOutcome(key, label, MET, "신혼부부 소득 기준 이내입니다.");
            }
            if (a.minorChildren() == null && income <= r.newlywedIncomeCap(Integer.MAX_VALUE)) {
                return new ConditionOutcome(key, label, UNKNOWN_INPUT, "미성년 자녀 수에 따라 신혼부부 소득 기준이 달라집니다.");
            }
            if (a.borrowerIncomeWon() == null) {
                return new ConditionOutcome(key, label, UNKNOWN_INPUT,
                        "채무자 본인 연소득을 입력하면 신혼가구 소득특례를 확인할 수 있습니다.");
            }
            return new ConditionOutcome(key, label, NOT_MET, "신혼부부 소득 기준과 소득특례 기준을 넘습니다.");
        }
        // 신혼이 아닌 자녀 가구: 공식 본문은 1자녀 9천만원·다자녀 1억원을 들지만 표는 신혼부부 기준이라 해석을 기관에 확인한다.
        if (a.minorChildren() == null) {
            return income <= r.multiChildIncomeCapWon()
                    ? new ConditionOutcome(key, label, UNKNOWN_INPUT, "미성년 자녀 수에 따라 소득 기준이 달라질 수 있습니다.")
                    : new ConditionOutcome(key, label, NOT_MET, "공식 안내의 최대 소득 기준을 넘습니다.");
        }
        long childCap = a.minorChildren() >= 2 ? r.multiChildIncomeCapWon()
                : a.minorChildren() == 1 ? r.oneChildIncomeCapWon() : r.baseIncomeCapWon();
        if (a.minorChildren() >= 1 && income <= childCap) {
            return new ConditionOutcome(key, label, REVIEW_REQUIRED,
                    "자녀 가구 소득 기준(1자녀 " + won(r.oneChildIncomeCapWon()) + "·다자녀 " + won(r.multiChildIncomeCapWon())
                            + ")의 적용 대상은 기관에 확인이 필요합니다.");
        }
        return new ConditionOutcome(key, label, NOT_MET, "소득 기준을 넘습니다.");
    }

    // ---------------------------------------------------------------- 디딤돌

    private ProductEvaluation evaluateDidimdol(PolicyLoanApplicant a, LocalDate today, int staleAfterDays) {
        DidimdolRules r = didimdol;
        List<ConditionOutcome> conditions = new ArrayList<>();
        conditions.add(purpose("실거주(대출 후 1개월 내 전입, 2년 이상 실거주)", a.purpose()));
        conditions.add(didimdolHouseholder(a, r));
        conditions.add(didimdolYoungSingle(a, r));
        conditions.add(atMostInt("NO_HOME", "세대원 전원 무주택", a.ownedHomeCount(), 0));
        conditions.add(didimdolIncome(a, r));
        conditions.add(atMost("NET_ASSET", "부부 합산 순자산 " + won(r.maxNetAssetWon()) + " 이하(" + r.netAssetBasis() + ")",
                a.netAssetWon(), r.maxNetAssetWon()));
        conditions.add(didimdolHouseArea(a, r));
        conditions.add(didimdolHousePrice(a, r));
        return product(PolicyLoanProduct.DIDIMDOL, r.source(), conditions, didimdolLimit(a, r),
                r.institutionReviews(), r.finalReviewNotice(), today, staleAfterDays);
    }

    private ConditionOutcome didimdolHouseholder(PolicyLoanApplicant a, DidimdolRules r) {
        String key = "HOUSEHOLDER";
        String label = "민법상 성년(만 " + r.adultAge() + "세 이상)인 세대주";
        if (a.age() != null && a.age() < r.adultAge()) {
            return new ConditionOutcome(key, label, NOT_MET, "민법상 성년이어야 합니다.");
        }
        if (a.age() == null || a.householder() == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "나이와 세대주 여부를 입력하면 확인할 수 있습니다.");
        }
        if (!a.householder()) {
            return new ConditionOutcome(key, label, REVIEW_REQUIRED,
                    "세대주의 배우자나 3개월 이내 결혼으로 세대주가 될 예정인 사람도 세대주로 볼 수 있어 기관 확인이 필요합니다.");
        }
        return new ConditionOutcome(key, label, MET, "성년 세대주입니다.");
    }

    private ConditionOutcome didimdolYoungSingle(PolicyLoanApplicant a, DidimdolRules r) {
        String key = "YOUNG_SINGLE_HOUSEHOLD";
        String label = "만 " + r.singleHouseholdMinAge() + "세 미만 단독·미혼 세대주는 원칙적으로 제외";
        if (Boolean.FALSE.equals(a.singleHousehold())
                || (a.age() != null && a.age() >= r.singleHouseholdMinAge())) {
            return new ConditionOutcome(key, label, NOT_APPLICABLE, "해당하지 않습니다.");
        }
        if (a.age() == null || a.singleHousehold() == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "나이와 단독·미혼 세대주 여부를 입력하면 확인할 수 있습니다.");
        }
        return new ConditionOutcome(key, label, REVIEW_REQUIRED,
                "원칙적으로 대출 대상이 아니며, 직계존속 등 부양 6개월 이상 같은 예외는 기관 확인이 필요합니다.");
    }

    private ConditionOutcome didimdolIncome(PolicyLoanApplicant a, DidimdolRules r) {
        String key = "INCOME";
        String label = "부부 합산 연소득 " + won(r.baseIncomeCapWon()) + " 이하(생애최초·2자녀 이상 "
                + won(r.firstTimeOrMultiChildIncomeCapWon()) + ", 신혼가구 " + won(r.newlywedIncomeCapWon()) + ")";
        Long income = a.householdIncomeWon();
        if (income == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "연소득을 입력하면 확인할 수 있습니다.");
        }
        Boolean multiChild = a.minorChildren() == null ? null : a.minorChildren() >= 2;
        long knownCap = r.baseIncomeCapWon();
        long possibleCap = r.baseIncomeCapWon();
        if (Boolean.TRUE.equals(a.firstTimeBuyer()) || Boolean.TRUE.equals(multiChild)) {
            knownCap = Math.max(knownCap, r.firstTimeOrMultiChildIncomeCapWon());
        }
        if (!Boolean.FALSE.equals(a.firstTimeBuyer()) || !Boolean.FALSE.equals(multiChild)) {
            possibleCap = Math.max(possibleCap, r.firstTimeOrMultiChildIncomeCapWon());
        }
        if (Boolean.TRUE.equals(a.newlywed())) {
            knownCap = Math.max(knownCap, r.newlywedIncomeCapWon());
        }
        if (!Boolean.FALSE.equals(a.newlywed())) {
            possibleCap = Math.max(possibleCap, r.newlywedIncomeCapWon());
        }
        if (income <= knownCap) {
            return new ConditionOutcome(key, label, MET, "해당 가구의 소득 기준 이내입니다.");
        }
        if (income <= possibleCap) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "신혼가구·생애최초·자녀 수에 따라 소득 기준이 달라집니다.");
        }
        return new ConditionOutcome(key, label, NOT_MET, "소득 기준을 넘습니다.");
    }

    /** 미혼 단독세대주(만 30세 이상)에게 더 엄격한 주택 기준이 적용되는지. null은 모름. */
    private Boolean usesSingleHouseCaps(PolicyLoanApplicant a, DidimdolRules r) {
        if (Boolean.FALSE.equals(a.singleHousehold())) {
            return false;
        }
        if (a.age() != null && a.age() < r.singleHouseholdMinAge()) {
            return false; // 만 30세 미만 단독세대주는 별도 조건(YOUNG_SINGLE_HOUSEHOLD)에서 다룬다.
        }
        if (a.singleHousehold() == null || a.age() == null) {
            return null;
        }
        return true;
    }

    private ConditionOutcome didimdolHouseArea(PolicyLoanApplicant a, DidimdolRules r) {
        String key = "HOUSE_AREA";
        String label = "주거전용면적 " + area(r.generalHouse().maxAreaM2()) + " 이하(수도권 밖 비도시 읍·면 "
                + area(r.generalHouse().eupMyeonMaxAreaM2()) + ", 만 30세 이상 미혼 단독세대주 "
                + area(r.singleHouse().maxAreaM2()) + "/" + area(r.singleHouse().eupMyeonMaxAreaM2()) + ")";
        if (a.exclusiveAreaM2() == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "전용면적을 입력하면 확인할 수 있습니다.");
        }
        Boolean eupMyeon = a.regionType() == null ? null : a.regionType() == RegionType.NON_METRO_EUP_MYEON;
        return byHouseRule(key, label, usesSingleHouseCaps(a, r),
                caps -> withinArea(a.exclusiveAreaM2(), caps, eupMyeon),
                r, "지역 구분에 따라 면적 기준이 달라집니다.");
    }

    private ConditionOutcome didimdolHousePrice(PolicyLoanApplicant a, DidimdolRules r) {
        String key = "HOUSE_PRICE";
        String label = "담보주택 평가액 " + won(r.generalHouse().maxPriceWon()) + " 이하(신혼·2자녀 이상 "
                + won(r.generalHouse().relaxedMaxPriceWon()) + ", 만 30세 이상 미혼 단독세대주 "
                + won(r.singleHouse().maxPriceWon()) + ")";
        if (a.housePriceWon() == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "주택 가격을 입력하면 확인할 수 있습니다.");
        }
        Boolean relaxed;
        if (Boolean.TRUE.equals(a.newlywed()) || (a.minorChildren() != null && a.minorChildren() >= 2)) {
            relaxed = true;
        } else if (Boolean.FALSE.equals(a.newlywed()) && a.minorChildren() != null) {
            relaxed = false;
        } else {
            relaxed = null;
        }
        return byHouseRule(key, label, usesSingleHouseCaps(a, r),
                caps -> withinPrice(a.housePriceWon(), caps, relaxed),
                r, "신혼가구·자녀 수에 따라 가격 기준이 달라집니다.");
    }

    /** 일반·단독세대주 기준 중 어느 쪽인지 모르면 두 기준이 같은 결과일 때만 확정한다. */
    private ConditionOutcome byHouseRule(String key, String label, Boolean single,
                                         Function<HouseCaps, ConditionResult> check,
                                         DidimdolRules r, String unknownDetail) {
        ConditionResult result;
        if (single == null) {
            ConditionResult general = check.apply(r.generalHouse());
            ConditionResult strict = check.apply(r.singleHouse());
            result = general == strict ? general : UNKNOWN_INPUT;
            if (result == UNKNOWN_INPUT) {
                return new ConditionOutcome(key, label, UNKNOWN_INPUT,
                        "나이와 미혼 단독세대주 여부에 따라 주택 기준이 달라집니다.");
            }
        } else {
            result = check.apply(single ? r.singleHouse() : r.generalHouse());
        }
        return switch (result) {
            case MET -> new ConditionOutcome(key, label, MET, "주택 기준 이내입니다.");
            case NOT_MET -> new ConditionOutcome(key, label, NOT_MET, "주택 기준을 넘습니다.");
            default -> new ConditionOutcome(key, label, UNKNOWN_INPUT, unknownDetail);
        };
    }

    private static ConditionResult withinArea(BigDecimal value, HouseCaps caps, Boolean eupMyeon) {
        return within(value.compareTo(caps.maxAreaM2()) <= 0, value.compareTo(caps.eupMyeonMaxAreaM2()) <= 0, eupMyeon);
    }

    private static ConditionResult withinPrice(long value, HouseCaps caps, Boolean relaxed) {
        if (caps.relaxedMaxPriceWon() == null) {
            return value <= caps.maxPriceWon() ? MET : NOT_MET;
        }
        return within(value <= caps.maxPriceWon(), value <= caps.relaxedMaxPriceWon(), relaxed);
    }

    /** 기본 상한 이내면 충족, 완화 상한 이내면 완화 대상 여부에 따라, 둘 다 넘으면 불충족. */
    private static ConditionResult within(boolean underBase, boolean underRelaxed, Boolean relaxedApplies) {
        if (underBase) {
            return MET;
        }
        if (!underRelaxed) {
            return NOT_MET;
        }
        if (relaxedApplies == null) {
            return UNKNOWN_INPUT;
        }
        return relaxedApplies ? MET : NOT_MET;
    }

    private LimitGuide didimdolLimit(PolicyLoanApplicant a, DidimdolRules r) {
        String common = r.ltvDtiDescription();
        if (Boolean.TRUE.equals(usesSingleHouseCaps(a, r))) {
            common = r.singleHouseLimitDescription() + " " + common;
        }
        if (a.contractDate() == null) {
            return LimitGuide.unavailable(LimitGuide.CONTRACT_DATE_REQUIRED,
                    "매매계약일에 따라 적용 한도가 다릅니다(" + boundaryText(r) + "). " + common);
        }
        Optional<LimitVersion> found = r.limitVersionFor(a.contractDate());
        if (found.isEmpty()) {
            return LimitGuide.unavailable(LimitGuide.CONTRACT_DATE_REQUIRED, common);
        }
        LimitVersion v = found.get();
        String description = "일반 " + won(v.generalWon()) + ", 생애최초 " + won(v.firstTimeBuyerWon())
                + ", 신혼가구·2자녀 이상 " + won(v.newlywedOrMultiChildWon()) + " 이내. " + common;
        Long max = null;
        Boolean multiChild = a.minorChildren() == null ? null : a.minorChildren() >= 2;
        if (Boolean.TRUE.equals(a.newlywed()) || Boolean.TRUE.equals(multiChild)) {
            max = v.newlywedOrMultiChildWon();
        } else if (Boolean.FALSE.equals(a.newlywed()) && Boolean.FALSE.equals(multiChild) && a.firstTimeBuyer() != null) {
            max = a.firstTimeBuyer() ? v.firstTimeBuyerWon() : v.generalWon();
        }
        if (Boolean.TRUE.equals(usesSingleHouseCaps(a, r)) || usesSingleHouseCaps(a, r) == null) {
            max = null; // 단독세대주 호당 한도가 따로 있어 구분이 확정될 때만 숫자를 준다.
        }
        return new LimitGuide(true, null, v.version(), max, description);
    }

    /** 규칙표의 한도 버전 경계에서 안내 문구를 만든다(날짜를 코드에 따로 적지 않는다). */
    static String boundaryText(DidimdolRules r) {
        return r.limitVersions().stream()
                .filter(v -> v.contractedTo() != null)
                .map(v -> v.contractedTo() + " 이전 계약은 이전 기준")
                .reduce((x, y) -> x + ", " + y)
                .orElse("계약일 기준");
    }

    // ---------------------------------------------------------------- 공통

    private ProductEvaluation product(PolicyLoanProduct product, RuleSource source, List<ConditionOutcome> conditions,
                                      LimitGuide limit, List<String> reviews, String notice,
                                      LocalDate today, int staleAfterDays) {
        boolean stale = source.sourceCheckedOn().plusDays(staleAfterDays).isBefore(today);
        ProductVerdict verdict;
        if (stale) {
            // 오래된 규칙으로 낸 결과(불충족 포함)를 최신처럼 보이지 않게 한다.
            verdict = ProductVerdict.NEEDS_CHECK;
        } else if (conditions.stream().anyMatch(c -> c.result() == NOT_MET)) {
            verdict = ProductVerdict.CONDITIONS_NOT_MET;
        } else if (conditions.stream().anyMatch(c -> c.result() == UNKNOWN_INPUT || c.result() == REVIEW_REQUIRED)) {
            verdict = ProductVerdict.NEEDS_CHECK;
        } else {
            verdict = ProductVerdict.REFERENCE_POSSIBLE;
        }
        return new ProductEvaluation(product, verdict, source, stale, List.copyOf(conditions), limit, reviews, notice);
    }

    private static ConditionOutcome purpose(String label, LoanPurpose purpose) {
        String key = "PURPOSE";
        if (purpose == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "구입 목적(실거주·투자)을 입력하면 확인할 수 있습니다.");
        }
        return purpose == LoanPurpose.OWNER_OCCUPANCY
                ? new ConditionOutcome(key, label, MET, "실거주 목적입니다.")
                : new ConditionOutcome(key, label, NOT_MET, "투자 목적은 이 상품의 실거주 요건과 맞지 않습니다.");
    }

    private static ConditionOutcome atMost(String key, String label, Long value, long cap) {
        if (value == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "값을 입력하면 확인할 수 있습니다.");
        }
        return value <= cap
                ? new ConditionOutcome(key, label, MET, "기준 이내입니다.")
                : new ConditionOutcome(key, label, NOT_MET, "기준을 넘습니다.");
    }

    private static ConditionOutcome atMostInt(String key, String label, Integer value, int cap) {
        return atMost(key, label, value == null ? null : value.longValue(), cap);
    }

    private static ConditionOutcome atLeast(String key, String label, Integer value, int min) {
        if (value == null) {
            return new ConditionOutcome(key, label, UNKNOWN_INPUT, "값을 입력하면 확인할 수 있습니다.");
        }
        return value >= min
                ? new ConditionOutcome(key, label, MET, "기준을 충족합니다.")
                : new ConditionOutcome(key, label, NOT_MET, "기준에 미달합니다.");
    }

    /** 억·천만 원 단위 금액 문구(공식 안내 표기와 같은 형식). */
    static String won(long amount) {
        long eok = amount / 100_000_000L;
        long rest = amount % 100_000_000L;
        if (eok > 0 && rest == 0) {
            return eok + "억원";
        }
        if (eok > 0) {
            BigDecimal value = BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(100_000_000L));
            return value.stripTrailingZeros().toPlainString() + "억원";
        }
        if (amount % 10_000_000L == 0) {
            return (amount / 10_000_000L) + "천만원";
        }
        return BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(10_000_000L)).stripTrailingZeros().toPlainString()
                + "천만원";
    }

    private static String won(Long amount) {
        return amount == null ? "-" : won(amount.longValue());
    }

    private static String area(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString() + "㎡";
    }
}
