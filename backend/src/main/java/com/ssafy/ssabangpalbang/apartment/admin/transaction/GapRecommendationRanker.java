package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 미매칭 묶음 거리 추천의 순위·근거 계산(상태 없음). 숨은 점수 없이 설명 가능한 규칙만 쓴다.
 *
 * <ul>
 *   <li>거리: 하버사인(지구 반경 {@value #EARTH_RADIUS_METERS}m), 정수 m 반올림.</li>
 *   <li>반경: 반올림 거리가 상한 이하인 단지만 후보.</li>
 *   <li>정렬: 거리(정수 m) 오름차순 → 동 번호 앞자리 일치 건수 내림차순 → {@code apartment.id} 오름차순.</li>
 *   <li>동률: 반경 안 다른 단지와 (반올림 전) 거리 차가 1m 미만이면 {@code distanceTied}. 최대 {@value #MAX_CANDIDATES}개에서 잘린 단지 중
 *       3번째와 1m 미만 차이인 수가 {@code hiddenTiedCount}.</li>
 * </ul>
 */
final class GapRecommendationRanker {

    static final double EARTH_RADIUS_METERS = 6_371_008.8;
    static final int MAX_CANDIDATES = 3;
    static final String NO_APARTMENT_IN_LEGAL_DONG = "NO_APARTMENT_IN_LEGAL_DONG";
    static final String NONE_WITHIN_RADIUS = "NONE_WITHIN_RADIUS";

    private static final double TIE_METERS = 1.0;
    // "등촌8단지", "신동아3차", "1,2단지"(번호 여러 개 → null)
    private static final Pattern COMPLEX_NUMBER = Pattern.compile("([0-9]+(?:\\s*[,·]\\s*[0-9]+)*)\\s*(단지|차)");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+");

    private GapRecommendationRanker() {
    }

    static double haversineMeters(double latitude1, double longitude1, double latitude2, double longitude2) {
        double phi1 = Math.toRadians(latitude1);
        double phi2 = Math.toRadians(latitude2);
        double deltaPhi = Math.toRadians(latitude2 - latitude1);
        double deltaLambda = Math.toRadians(longitude2 - longitude1);
        double a = Math.sin(deltaPhi / 2) * Math.sin(deltaPhi / 2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.sin(deltaLambda / 2) * Math.sin(deltaLambda / 2);
        return 2 * EARTH_RADIUS_METERS * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** 단지명에서 단지·차수 번호. 번호가 정확히 하나면 그 값, 여러 개("1,2단지")·없으면 null. */
    static Integer complexNumber(String name) {
        if (name == null) {
            return null;
        }
        Set<Integer> numbers = new LinkedHashSet<>();
        Matcher matcher = COMPLEX_NUMBER.matcher(name);
        while (matcher.find()) {
            Matcher number = NUMBER.matcher(matcher.group(1));
            while (number.find()) {
                try {
                    numbers.add(Integer.parseInt(number.group()));
                } catch (NumberFormatException exception) {
                    return null;
                }
            }
        }
        return numbers.size() == 1 ? numbers.iterator().next() : null;
    }

    /** {@code |buildYear − 준공연도|}. 둘 중 하나라도 해석할 수 없으면 null. */
    static Integer buildYearDiff(String buildYear, String completionYearMonth) {
        Integer built = year(buildYear);
        Integer completed = completionYearMonth == null || completionYearMonth.length() < 4
                ? null
                : year(completionYearMonth.substring(0, 4));
        return built == null || completed == null ? null : Math.abs(built - completed);
    }

    /**
     * @param dongSeriesCount 동 번호 앞자리 → 그 앞자리 원문 건수
     */
    static Ranking rank(
            double latitude,
            double longitude,
            List<Point> apartments,
            int maxDistanceMeters,
            IntUnaryOperator dongSeriesCount,
            String buildYear
    ) {
        if (apartments.isEmpty()) {
            return new Ranking(List.of(), List.of(), 0, NO_APARTMENT_IN_LEGAL_DONG, null);
        }
        List<Ranked> all = new ArrayList<>();
        for (Point apartment : apartments) {
            double distance = haversineMeters(latitude, longitude, apartment.latitude(), apartment.longitude());
            Integer complexNumber = complexNumber(apartment.name());
            all.add(new Ranked(
                    apartment,
                    distance,
                    (int) Math.round(distance),
                    complexNumber,
                    complexNumber == null ? null : dongSeriesCount.applyAsInt(complexNumber),
                    buildYearDiff(buildYear, apartment.completionYearMonth()),
                    false,
                    0
            ));
        }
        List<Ranked> within = all.stream()
                .filter(ranked -> ranked.distanceMeters() <= maxDistanceMeters)
                .sorted(Comparator.comparingInt(Ranked::distanceMeters)
                        .thenComparing(ranked -> ranked.dongSeriesMatchCount() == null ? 0 : ranked.dongSeriesMatchCount(),
                                Comparator.reverseOrder())
                        .thenComparingLong(ranked -> ranked.apartment().id()))
                .toList();
        if (within.isEmpty()) {
            int nearest = all.stream().mapToInt(Ranked::distanceMeters).min().orElseThrow();
            return new Ranking(List.of(), List.of(), 0, NONE_WITHIN_RADIUS, nearest);
        }
        List<Ranked> sorted = new ArrayList<>();
        for (int index = 0; index < within.size(); index++) {
            Ranked current = within.get(index);
            boolean tied = false;
            for (Ranked other : within) {
                if (other != current && Math.abs(other.rawDistance() - current.rawDistance()) < TIE_METERS) {
                    tied = true;
                    break;
                }
            }
            sorted.add(current.withRankAndTie(index + 1, tied));
        }
        List<Ranked> top = sorted.subList(0, Math.min(MAX_CANDIDATES, sorted.size()));
        int hiddenTied = 0;
        if (sorted.size() > MAX_CANDIDATES) {
            double third = sorted.get(MAX_CANDIDATES - 1).rawDistance();
            for (Ranked hidden : sorted.subList(MAX_CANDIDATES, sorted.size())) {
                if (Math.abs(hidden.rawDistance() - third) < TIE_METERS) {
                    hiddenTied++;
                }
            }
        }
        return new Ranking(List.copyOf(top), List.copyOf(sorted), hiddenTied, null, null);
    }

    private static Integer year(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (!trimmed.matches("[0-9]{4}")) {
            return null;
        }
        return Integer.parseInt(trimmed);
    }

    /** 순위를 매길 단지 좌표와 근거 계산에 필요한 값. */
    record Point(long id, String name, double latitude, double longitude, String completionYearMonth) {
    }

    /**
     * @param rawDistance  반올림 전 거리(m). 동률 판정용
     * @param rank         1부터. 반경 안 정렬 순서
     */
    record Ranked(
            Point apartment,
            double rawDistance,
            int distanceMeters,
            Integer complexNumber,
            Integer dongSeriesMatchCount,
            Integer buildYearDiff,
            boolean distanceTied,
            int rank
    ) {

        Ranked withRankAndTie(int newRank, boolean tied) {
            return new Ranked(apartment, rawDistance, distanceMeters, complexNumber, dongSeriesMatchCount, buildYearDiff,
                    tied, newRank);
        }
    }

    /**
     * @param top          최대 {@value #MAX_CANDIDATES}개
     * @param withinRadius 반경 안 전체(정렬 순서). 보정 측정용
     * @param emptyReason  후보 0개일 때 {@link #NO_APARTMENT_IN_LEGAL_DONG} 또는 {@link #NONE_WITHIN_RADIUS}
     * @param nearestDistanceMeters {@link #NONE_WITHIN_RADIUS}일 때 가장 가까운 단지 거리
     */
    record Ranking(
            List<Ranked> top,
            List<Ranked> withinRadius,
            int hiddenTiedCount,
            String emptyReason,
            Integer nearestDistanceMeters
    ) {
    }
}
