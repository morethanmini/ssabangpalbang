package com.ssafy.ssabangpalbang.apartment.admin.warning;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.support.RoadAddressKey;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 원문 ↔ 아파트 차이 경고 계산(상태 없음). S15P31F104-226 검수 조회(저장 거래 연결)와 207 결손 묶음·목록(후보 아파트마다,
 * 2026-10-26 사용자 결정 D5)이 같은 규칙을 쓴다. 경고는 확인 필요 표시이며 오매칭 확정이 아니다.
 *
 * <ul>
 *   <li>{@link SourceWarning#ADDRESS_MISMATCH}: 원문 도로명 키가 있고 아파트 주소의 도로명 키도 있는데, 원문 도로명 키 후보(매처
 *       스냅샷: 아파트 주소 + 병합 흡수 별칭)에 이 아파트가 없다. 또는 원문 법정동(sggCd + umdCd)과 아파트 법정동이 다르다.
 *       아파트 주소가 도로명이 아니어서 비교할 수 없으면 도로명 차이는 보지 않는다.</li>
 *   <li>{@link SourceWarning#BUILD_YEAR_GAP}: 원문 {@code buildYear}와 아파트 준공연도 차이가 {@value #BUILD_YEAR_GAP_YEARS}년 이상.</li>
 *   <li>{@link SourceWarning#MULTIPLE_ROAD_CANDIDATES}: 원문 도로명 키 후보가 2개 이상(같은 주소 다른 단지).</li>
 * </ul>
 */
public final class SourceWarnings {

    public static final int BUILD_YEAR_GAP_YEARS = 3;

    private static final Pattern FIVE_DIGITS = Pattern.compile("[0-9]{5}");
    private static final Pattern TEN_DIGITS = Pattern.compile("[0-9]{10}");
    private static final Pattern YEAR = Pattern.compile("[0-9]{4}");

    private SourceWarnings() {
    }

    /**
     * 원문 도로명 키의 후보 아파트 id(매처 스냅샷 기준). 원문이 없거나 도로명·시군구가 없으면 빈 목록.
     */
    public static List<Long> roadCandidateIds(ApartmentMatchSnapshot snapshot, AptTradeItem source) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (source == null) {
            return List.of();
        }
        return snapshot.roadCandidateIds(
                source.sigunguCode(), source.roadName(), source.roadMainNumber(), source.roadSubNumber()
        );
    }

    /**
     * @param roadCandidateIds 원문 도로명 키의 후보 아파트 id(매처 스냅샷 기준, {@link #roadCandidateIds})
     * @return 경고 코드(선언 순서). 원문이 없으면 빈 목록
     */
    public static List<SourceWarning> of(
            long apartmentId,
            String apartmentAddress,
            String apartmentLegalDongCode,
            String completionYearMonth,
            AptTradeItem source,
            List<Long> roadCandidateIds
    ) {
        if (source == null) {
            return List.of();
        }
        List<SourceWarning> warnings = new ArrayList<>();
        String sourceRoad = RoadAddressKey.fromParts(source.roadName(), source.roadMainNumber(), source.roadSubNumber());
        String apartmentRoad = RoadAddressKey.fromFullAddress(apartmentAddress);
        boolean roadMismatch = !sourceRoad.isEmpty()
                && !apartmentRoad.isEmpty()
                && !roadCandidateIds.contains(apartmentId);
        String sourceLegalDong = legalDongCode(source);
        String apartmentLegalDong = trim(apartmentLegalDongCode);
        boolean legalDongMismatch = sourceLegalDong != null
                && TEN_DIGITS.matcher(apartmentLegalDong).matches()
                && !sourceLegalDong.equals(apartmentLegalDong);
        if (roadMismatch || legalDongMismatch) {
            warnings.add(SourceWarning.ADDRESS_MISMATCH);
        }
        Integer sourceYear = year(source.buildYear());
        Integer apartmentYear = completionYearMonth == null || completionYearMonth.length() < 4
                ? null
                : year(completionYearMonth.substring(0, 4));
        if (sourceYear != null && apartmentYear != null
                && Math.abs(sourceYear - apartmentYear) >= BUILD_YEAR_GAP_YEARS) {
            warnings.add(SourceWarning.BUILD_YEAR_GAP);
        }
        if (roadCandidateIds.size() >= 2) {
            warnings.add(SourceWarning.MULTIPLE_ROAD_CANDIDATES);
        }
        return warnings;
    }

    /** 원문 법정동코드 10자리(sggCd·umdCd 모두 5자리 숫자일 때). 아니면 null. */
    public static String legalDongCode(AptTradeItem source) {
        String sgg = trim(source.sigunguCode());
        String umd = trim(source.legalDongCode());
        return FIVE_DIGITS.matcher(sgg).matches() && FIVE_DIGITS.matcher(umd).matches() ? sgg + umd : null;
    }

    /** 도로명 + 본번[-부번](선행 0 제거, 부번 0이면 생략). 도로명이 없으면 null. */
    public static String roadAddress(AptTradeItem source) {
        String road = trim(source.roadName());
        if (road.isEmpty()) {
            return null;
        }
        String main = number(source.roadMainNumber());
        String sub = number(source.roadSubNumber());
        StringBuilder address = new StringBuilder(road);
        if (main != null) {
            address.append(' ').append(main);
            if (sub != null && !"0".equals(sub)) {
                address.append('-').append(sub);
            }
        }
        return address.toString();
    }

    private static Integer year(String value) {
        String trimmed = trim(value);
        return YEAR.matcher(trimmed).matches() ? Integer.parseInt(trimmed) : null;
    }

    private static String number(String value) {
        String trimmed = trim(value);
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return Integer.toString(Integer.parseInt(trimmed));
        } catch (NumberFormatException exception) {
            return trimmed;
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
