package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.region.domain.SeoulDistrict;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * aptSeq 묶음 원문 → 대표 주소(미매칭 거리 추천, 상태 없음). 입력은 {@code gap_key}별 최신 원문 1건씩(원문이 없으면 PENDING 결손 payload)이다.
 *
 * <ul>
 *   <li>지번 우선: 최빈 (법정동코드 10자리, 지번). 동수면 지번 사전순 → 법정동코드 사전순. 주소 = {@code "{접두}{umdNm} {지번}"}.</li>
 *   <li>도로명: 최빈 (sggCd, {@link TransactionGapPayloads#roadAddress} 값). 동수면 도로명 사전순 → sggCd 사전순.
 *       주소 = {@code "{접두}{roadNm} {본번[-부번]}"}.</li>
 *   <li>접두: {@link SeoulDistrict}에 있는 sggCd면 {@code "서울특별시 {구} "}, 아니면 없음(카카오 결과 {@code b_code} 확인이 동명이동을 막는다).</li>
 *   <li>대표 법정동: 지번이 있으면 그 지번의 법정동, 없으면 최빈 도로명 원문 중 최빈 법정동(동수면 사전순).</li>
 * </ul>
 */
final class AptSeqRepresentativeAddress {

    private static final Pattern LEGAL_DONG_CODE = Pattern.compile("[0-9]{10}");
    private static final Pattern NUMERIC_DONG = Pattern.compile("[0-9]{3,4}");

    private AptSeqRepresentativeAddress() {
    }

    static Representative of(Collection<AptTradeItem> items) {
        Map<JibunKey, Integer> jibuns = new HashMap<>();
        Map<RoadKey, Integer> roads = new HashMap<>();
        Map<String, Integer> buildYears = new HashMap<>();
        Map<Integer, Integer> dongSeries = new TreeMap<>();
        int numericDongCount = 0;
        for (AptTradeItem item : items) {
            String legalDongCode = legalDongCode(item);
            String jibun = TransactionGapPayloads.trim(item.jibun());
            if (legalDongCode != null && !jibun.isEmpty()) {
                jibuns.merge(new JibunKey(legalDongCode, jibun), 1, Integer::sum);
            }
            String road = TransactionGapPayloads.roadAddress(item);
            String sgg = TransactionGapPayloads.trim(item.sigunguCode());
            if (road != null && !sgg.isEmpty()) {
                roads.merge(new RoadKey(sgg, road), 1, Integer::sum);
            }
            String buildYear = TransactionGapPayloads.trim(item.buildYear());
            if (!buildYear.isEmpty()) {
                buildYears.merge(buildYear, 1, Integer::sum);
            }
            Integer series = dongSeries(item.aptDong());
            if (series != null) {
                numericDongCount++;
                dongSeries.merge(series, 1, Integer::sum);
            }
        }

        Optional<Map.Entry<JibunKey, Integer>> jibun = mostFrequent(jibuns,
                Comparator.comparing(JibunKey::jibun).thenComparing(JibunKey::legalDongCode));
        Optional<Map.Entry<RoadKey, Integer>> road = mostFrequent(roads,
                Comparator.comparing(RoadKey::road).thenComparing(RoadKey::sggCode));

        String legalDongCode = jibun.map(entry -> entry.getKey().legalDongCode())
                .orElseGet(() -> road.flatMap(entry -> mostFrequentValue(items,
                        item -> entry.getKey().equals(roadKey(item)),
                        AptSeqRepresentativeAddress::legalDongCode
                )).orElse(null));
        String legalDongName = legalDongCode == null ? null : mostFrequentValue(items,
                item -> legalDongCode.equals(legalDongCode(item)),
                item -> blankToNull(item.legalDongName())
        ).orElse(null);

        String jibunAddress = null;
        Integer jibunCount = null;
        if (jibun.isPresent() && legalDongName != null) {
            jibunAddress = prefix(legalDongCode.substring(0, 5)) + legalDongName + " " + jibun.get().getKey().jibun();
            jibunCount = jibun.get().getValue();
        }
        String roadAddress = road.map(entry -> prefix(entry.getKey().sggCode()) + entry.getKey().road()).orElse(null);
        Integer roadCount = road.map(Map.Entry::getValue).orElse(null);
        String buildYear = mostFrequent(buildYears, Comparator.<String>naturalOrder())
                .map(Map.Entry::getKey)
                .orElse(null);
        return new Representative(
                legalDongCode,
                legalDongName,
                jibunAddress,
                jibunCount,
                roadAddress,
                roadCount,
                items.size(),
                buildYear,
                numericDongCount,
                Map.copyOf(dongSeries)
        );
    }

    /**
     * 동 값 → 동 번호 앞자리(근거 표시용 휴리스틱, 매처와 무관). 앞뒤 공백·끝 "동"을 떼고 숫자 3~4자리면 {@code n / 100}
     * (101 → 1, 1201 → 12). 아니면 null.
     */
    static Integer dongSeries(String aptDong) {
        String value = TransactionGapPayloads.trim(aptDong);
        if (value.endsWith("동")) {
            value = value.substring(0, value.length() - 1).trim();
        }
        if (!NUMERIC_DONG.matcher(value).matches()) {
            return null;
        }
        return Integer.parseInt(value) / 100;
    }

    /** 시군구 코드 → 카카오 질의 접두. 서울 25개 구가 아니면 빈 문자열. */
    static String prefix(String sggCode) {
        return SeoulDistrict.findByCode(sggCode)
                .map(district -> SeoulDistrict.CITY_NAME + " " + district.getDistrictName() + " ")
                .orElse("");
    }

    private static String legalDongCode(AptTradeItem item) {
        String code = TransactionGapPayloads.legalDongCode(item);
        return code != null && LEGAL_DONG_CODE.matcher(code).matches() ? code : null;
    }

    private static RoadKey roadKey(AptTradeItem item) {
        String road = TransactionGapPayloads.roadAddress(item);
        String sgg = TransactionGapPayloads.trim(item.sigunguCode());
        return road == null || sgg.isEmpty() ? null : new RoadKey(sgg, road);
    }

    private static String blankToNull(String value) {
        String trimmed = TransactionGapPayloads.trim(value);
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 가장 많은 키. 동수면 {@code tieBreak} 오름차순 첫 키. */
    private static <K> Optional<Map.Entry<K, Integer>> mostFrequent(Map<K, Integer> counts, Comparator<K> tieBreak) {
        return counts.entrySet().stream()
                .min(Map.Entry.<K, Integer>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey(tieBreak)));
    }

    /** 조건에 맞는 원문에서 가장 많은 값(null 제외). 동수면 사전순. */
    private static Optional<String> mostFrequentValue(
            Collection<AptTradeItem> items,
            Predicate<AptTradeItem> filter,
            Function<AptTradeItem, String> value
    ) {
        Map<String, Integer> counts = new HashMap<>();
        items.stream()
                .filter(filter)
                .map(value)
                .filter(Objects::nonNull)
                .forEach(key -> counts.merge(key, 1, Integer::sum));
        return mostFrequent(counts, Comparator.<String>naturalOrder()).map(Map.Entry::getKey);
    }

    private record JibunKey(String legalDongCode, String jibun) {
    }

    private record RoadKey(String sggCode, String road) {
    }

    /**
     * 지금 원문 기준 대표 값.
     *
     * @param legalDongCode     대표 법정동코드 10자리. 지번·도로명 원문에 올바른 법정동이 없으면 null
     * @param jibunAddress      카카오에 보낼 최빈 지번 주소. 없으면 null
     * @param roadAddress       카카오에 보낼 최빈 도로명 주소. 없으면 null
     * @param addressTotal      계산에 쓴 원문 건수
     * @param numericDongCount  동 값이 숫자 3~4자리(끝 "동" 허용)인 원문 건수
     * @param dongSeriesCounts  동 번호 앞자리 → 원문 건수
     */
    record Representative(
            String legalDongCode,
            String legalDongName,
            String jibunAddress,
            Integer jibunCount,
            String roadAddress,
            Integer roadCount,
            int addressTotal,
            String buildYear,
            int numericDongCount,
            Map<Integer, Integer> dongSeriesCounts
    ) {

        /** 카카오에 물을 주소가 있다(법정동코드 10자리 + 지번 또는 도로명). */
        boolean hasAddress() {
            return legalDongCode != null && (jibunAddress != null || roadAddress != null);
        }

        int dongSeriesCount(Integer series) {
            return series == null ? 0 : dongSeriesCounts.getOrDefault(series, 0);
        }

        /** 캐시와 비교할 대표 주소(지번·도로명·법정동)가 같다. */
        boolean sameAddress(String otherJibun, String otherRoad, String otherLegalDongCode) {
            return Objects.equals(jibunAddress, otherJibun)
                    && Objects.equals(roadAddress, otherRoad)
                    && Objects.equals(legalDongCode, otherLegalDongCode);
        }

        static List<AptTradeItem> parse(Collection<String> payloads) {
            return payloads.stream()
                    .map(TransactionGapPayloads::item)
                    .flatMap(Optional::stream)
                    .toList();
        }
    }
}
