package com.ssafy.ssabangpalbang.fieldvisit.catalog;

import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistPersonalizationInput;

import java.time.YearMonth;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI-009(S15P31F104-46) 단지 특성. 공공데이터(준공년월·세대수·주차대수)로만 판단하고, 값이 없으면 판단하지 않는다.
 *
 * <p>기준값 근거(2026-10-28 운영 단지 2,873개 집계): 준공 30년 이상 733개(26%), 세대당 주차 1대 미만 872개(30%).
 * 20년 기준은 69%가 해당돼 구분이 되지 않아 재건축 연한으로 익숙한 30년을 쓴다.</p>
 *
 * <p>연식·주차 수치만으로 결함이나 불편을 단정하지 않는다. 이유 문구는 "한 번 더 확인"으로만 쓴다.</p>
 */
public enum ApartmentTrait {

    /** 준공 30년 이상. 관리 상태 항목을 더 본다. */
    AGED(List.of("MAINTENANCE"), "준공 30년이 넘은 단지라 관리 상태를 한 번 더 확인해요"),
    /** 세대당 주차 1대 미만. 주차 항목을 더 본다. */
    PARKING_TIGHT(List.of("PARKING"), "세대당 주차 대수가 1대보다 적은 단지라 주차를 한 번 더 확인해요");

    static final int AGED_YEARS = 30;
    private static final Pattern YEAR_MONTH = Pattern.compile("^(\\d{4})-?(\\d{2})$");
    static final double PARKING_PER_HOUSEHOLD = 1.0;

    private final List<String> conditionTags;
    private final String reason;

    ApartmentTrait(List<String> conditionTags, String reason) {
        this.conditionTags = conditionTags;
        this.reason = reason;
    }

    public List<String> conditionTags() {
        return conditionTags;
    }

    /** 사용자에게 보이는 선택 이유. */
    public String reason() {
        return reason;
    }

    public boolean matches(ChecklistCatalogItem item) {
        return item.conditionTagsOrEmpty().stream().anyMatch(conditionTags::contains);
    }

    /** {@code now}: 판단 기준 년월(서울). 준공년월부터 만 30년이 지났으면 AGED. */
    public static Set<ApartmentTrait> of(ChecklistPersonalizationInput.ApartmentSection apartment, YearMonth now) {
        Set<ApartmentTrait> traits = EnumSet.noneOf(ApartmentTrait.class);
        if (apartment == null) {
            return traits;
        }
        YearMonth completion = completionYearMonth(apartment.completionYearMonth());
        if (completion != null && !completion.plusYears(AGED_YEARS).isAfter(now)) {
            traits.add(AGED);
        }
        Integer households = apartment.householdCount();
        Integer parking = apartment.parkingSpaceCount();
        if (households != null && households > 0 && parking != null && parking >= 0
                && (double) parking / households < PARKING_PER_HOUSEHOLD) {
            traits.add(PARKING_TIGHT);
        }
        return traits;
    }

    /** "YYYY-MM" 또는 "YYYYMM"만 받는다. 형식이 다르면 판단하지 않는다. */
    private static YearMonth completionYearMonth(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = YEAR_MONTH.matcher(value.trim());
        if (!matcher.matches()) {
            return null;
        }
        int year = Integer.parseInt(matcher.group(1));
        int month = Integer.parseInt(matcher.group(2));
        if (year < 1900 || month < 1 || month > 12) {
            return null;
        }
        return YearMonth.of(year, month);
    }
}
