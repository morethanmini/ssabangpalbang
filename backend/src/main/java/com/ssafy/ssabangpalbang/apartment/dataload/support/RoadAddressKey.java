package com.ssafy.ssabangpalbang.apartment.dataload.support;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 도로명 주소 비교 키({@code 도로명|본번|부번}). 앞의 시도·시군구를 뗀다.
 *
 * <p>시도는 정식 이름(서울특별시, 경기도, 강원특별자치도, 전북특별자치도, 제주특별자치도 등)과 카카오 주소 검색이 돌려주는
 * 약칭(서울, 경기, 강원, 전북, 제주 등)을 모두 뗀다. 약칭을 떼지 못하면 "서울 강남구 개포로 311"이 "서울특별시 강남구 개포로 311"과
 * 다른 키가 되어 중복 확인·동기화 보류·실거래 매칭이 수동 단지를 놓친다(2026-10-26 검토 B High).
 */
public final class RoadAddressKey {

    private static final Pattern PROVINCE = Pattern.compile(
            "^(?:\\S+(?:특별시|광역시|특별자치시|특별자치도|도)"
                    + "|서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|전북|전남|경북|경남|제주)\\s+"
    );
    private static final Pattern DISTRICT = Pattern.compile("^\\S+(시|군|구)\\s+");
    private static final Pattern ROAD_ADDRESS = Pattern.compile("^(.+?)\\s+(\\d+)(?:-(\\d+))?");

    private RoadAddressKey() {
    }

    public static String fromFullAddress(String address) {
        if (address == null || address.isBlank()) {
            return "";
        }
        String normalized = address.trim().replaceAll("\\s+", " ");
        normalized = PROVINCE.matcher(normalized).replaceFirst("");
        String previous;
        do {
            previous = normalized;
            normalized = DISTRICT.matcher(normalized).replaceFirst("");
        } while (!previous.equals(normalized));

        Matcher matcher = ROAD_ADDRESS.matcher(normalized);
        if (!matcher.find()) {
            return "";
        }
        String roadName = matcher.group(1).replaceAll("\\s+", "");
        if (!roadName.endsWith("로") && !roadName.endsWith("길")) {
            return "";
        }
        try {
            int mainNumber = Integer.parseInt(matcher.group(2));
            int subNumber = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
            return roadName + "|" + mainNumber + "|" + subNumber;
        } catch (NumberFormatException exception) {
            return "";
        }
    }

    public static String fromParts(String roadName, String mainNumber, String subNumber) {
        if (roadName == null || roadName.isBlank() || mainNumber == null || mainNumber.isBlank()) {
            return "";
        }
        try {
            String normalizedRoadName = roadName.replaceAll("\\s+", "");
            int normalizedMainNumber = Integer.parseInt(mainNumber.trim());
            int normalizedSubNumber = subNumber == null || subNumber.isBlank()
                    ? 0 : Integer.parseInt(subNumber.trim());
            return normalizedRoadName + "|" + normalizedMainNumber + "|" + normalizedSubNumber;
        } catch (NumberFormatException exception) {
            return "";
        }
    }
}
