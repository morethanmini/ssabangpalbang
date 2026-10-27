package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.apartment.dataload.support.RoadAddressKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 매칭용 불변 인덱스. Job 1회 실행 동안 쓰며, 생성 후 바뀌지 않는다.
 * 모든 후보 목록은 apartment id 오름차순이다(같은 입력이면 항상 같은 결과). 병합 흡수 별칭(S15P31F104-238)은 대표 아파트
 * id의 후보로 들어가므로 한 목록에 같은 id가 이름키를 달리해 여러 번 있을 수 있다.
 * Spring Batch {@code ExecutionContext}에 넣지 않는다(DB에 직렬화된다).
 *
 * <p>수동 규칙은 살아 있는 규칙(수동 매칭)과 지운 규칙(자동 매칭 금지 표시, 2026-10-21 사용자 결정 D2)으로 나눠 둔다.
 */
public final class ApartmentMatchSnapshot {

    private final Map<RuleKey, Long> manualRules;
    private final Map<RuleKey, Set<Long>> deletedRules;
    private final Map<String, List<Candidate>> roadIndex;
    private final Map<String, List<Candidate>> nameIndex;
    private final Map<String, List<Candidate>> legalDongIndex;
    private final int apartmentCount;
    private final int aliasCount;

    private ApartmentMatchSnapshot(
            Map<RuleKey, Long> manualRules,
            Map<RuleKey, Set<Long>> deletedRules,
            Map<String, List<Candidate>> roadIndex,
            Map<String, List<Candidate>> nameIndex,
            Map<String, List<Candidate>> legalDongIndex,
            int apartmentCount,
            int aliasCount
    ) {
        this.manualRules = manualRules;
        this.deletedRules = deletedRules;
        this.roadIndex = roadIndex;
        this.nameIndex = nameIndex;
        this.legalDongIndex = legalDongIndex;
        this.apartmentCount = apartmentCount;
        this.aliasCount = aliasCount;
    }

    public static ApartmentMatchSnapshot of(Collection<ApartmentRow> apartments, Collection<MatchRuleRow> rules) {
        return of(apartments, List.of(), rules);
    }

    /**
     * @param absorbedAliases 병합으로 흡수된 단지코드의 이름·주소(S15P31F104-238). {@code id}는 대표 아파트 id다. 대표 아파트의
     *                        후보로 같은 인덱스에 들어가며, 한 인덱스 목록에 같은 아파트가 여러 번 있을 수 있다(이름키가 다르면).
     *                        매처는 후보를 아파트 id 기준으로 센다
     */
    public static ApartmentMatchSnapshot of(
            Collection<ApartmentRow> apartments,
            Collection<ApartmentRow> absorbedAliases,
            Collection<MatchRuleRow> rules
    ) {
        Objects.requireNonNull(apartments, "apartments");
        Objects.requireNonNull(absorbedAliases, "absorbedAliases");
        Objects.requireNonNull(rules, "rules");
        List<ApartmentRow> sorted = apartments.stream()
                .sorted(Comparator.comparingLong(ApartmentRow::id))
                .toList();
        List<ApartmentRow> sortedAliases = absorbedAliases.stream()
                .sorted(Comparator.comparingLong(ApartmentRow::id)
                        .thenComparing(ApartmentRow::name, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ApartmentRow::address, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();

        Map<String, List<Candidate>> road = new HashMap<>();
        Map<String, List<Candidate>> name = new HashMap<>();
        Map<String, List<Candidate>> legalDong = new HashMap<>();
        for (ApartmentRow apartment : sorted) {
            index(apartment, road, name, legalDong);
        }
        for (ApartmentRow alias : sortedAliases) {
            index(alias, road, name, legalDong);
        }
        // 별칭 후보를 뒤에 넣었으므로 id 오름차순으로 다시 맞춘다(안정 정렬이라 같은 id는 아파트 행 후보가 먼저다).
        Comparator<Candidate> byId = Comparator.comparingLong(Candidate::id);
        road.values().forEach(candidates -> candidates.sort(byId));
        name.values().forEach(candidates -> candidates.sort(byId));
        legalDong.values().forEach(candidates -> candidates.sort(byId));

        Map<RuleKey, Long> manual = rules.stream()
                .filter(rule -> !rule.deleted())
                .collect(Collectors.toMap(
                        rule -> new RuleKey(trim(rule.aptSeq()), trim(rule.aptDong())),
                        MatchRuleRow::apartmentId,
                        (first, second) -> {
                            // DB 부분 UNIQUE(apt_seq, apt_dong)는 원문 기준이라, 앞뒤 공백만 다른 규칙이 서로 다른 단지를
                            // 가리킬 수 있다. 임의로 고르지 않고 스냅샷 생성을 실패시킨다.
                            if (!first.equals(second)) {
                                throw new IllegalStateException(
                                        "앞뒤 공백을 제거하면 같은 수동 매칭 규칙이 서로 다른 단지를 가리킵니다: "
                                                + first + ", " + second
                                );
                            }
                            return first;
                        }
                ));
        // 같은 키의 지운 규칙은 여러 개일 수 있다(만들고 지우기를 반복). 금지 판정은 아파트별이다.
        Map<RuleKey, Set<Long>> deleted = new HashMap<>();
        for (MatchRuleRow rule : rules) {
            if (rule.deleted()) {
                deleted.computeIfAbsent(new RuleKey(trim(rule.aptSeq()), trim(rule.aptDong())), key -> new HashSet<>())
                        .add(rule.apartmentId());
            }
        }

        return new ApartmentMatchSnapshot(
                Map.copyOf(manual),
                deleted.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                        Map.Entry::getKey,
                        entry -> Set.copyOf(entry.getValue())
                )),
                freeze(road),
                freeze(name),
                freeze(legalDong),
                sorted.size(),
                sortedAliases.size()
        );
    }

    /** 아파트 행 또는 흡수 별칭 1건을 세 인덱스에 넣는다. 같은 목록에 같은 후보(id·이름키)는 한 번만 넣는다. */
    private static void index(
            ApartmentRow row,
            Map<String, List<Candidate>> road,
            Map<String, List<Candidate>> name,
            Map<String, List<Candidate>> legalDong
    ) {
        Candidate candidate = new Candidate(row.id(), ApartmentNameKey.of(row.name(), row.dongName()));
        String lawdCode = trim(row.districtCode());
        String roadPart = RoadAddressKey.fromFullAddress(row.address());
        if (!lawdCode.isEmpty() && !roadPart.isEmpty()) {
            addOnce(road.computeIfAbsent(roadKey(lawdCode, roadPart), key -> new ArrayList<>()), candidate);
        }
        String legalDongCode = trim(row.legalDongCode());
        if (!legalDongCode.isEmpty()) {
            addOnce(legalDong.computeIfAbsent(legalDongCode, key -> new ArrayList<>()), candidate);
            if (!candidate.nameKey().isEmpty()) {
                addOnce(name.computeIfAbsent(nameKey(legalDongCode, candidate.nameKey()), key -> new ArrayList<>()),
                        candidate);
            }
        }
    }

    private static void addOnce(List<Candidate> candidates, Candidate candidate) {
        if (!candidates.contains(candidate)) {
            candidates.add(candidate);
        }
    }

    static String roadKey(String lawdCode, String roadPart) {
        return lawdCode + "|" + roadPart;
    }

    static String nameKey(String legalDongCode, String normalizedName) {
        return legalDongCode + "|" + normalizedName;
    }

    /** 살아 있는 수동 규칙 apartment id. 없으면 null. */
    Long manualRule(String aptSeq, String aptDong) {
        return manualRules.get(new RuleKey(aptSeq, aptDong));
    }

    /** 이 키에서 지운 규칙이 가리키던 apartment id(자동 매칭 금지 대상). 없으면 빈 집합. */
    Set<Long> deletedRuleApartments(String aptSeq, String aptDong) {
        return deletedRules.getOrDefault(new RuleKey(aptSeq, aptDong), Set.of());
    }

    /**
     * 실거래 원문 도로명(시군구 + 도로명 + 본번·부번)과 같은 도로명 키의 후보 아파트 id(중복 없음, 오름차순). 도로명이 없거나
     * 후보가 없으면 빈 목록. 226 검수 조회의 "같은 도로명 키 후보 2개 이상" 경고가 쓴다(매처와 같은 키 정규화).
     */
    public List<Long> roadCandidateIds(String sggCd, String roadNm, String roadNmBonbun, String roadNmBubun) {
        String lawdCode = trim(sggCd);
        String roadPart = RoadAddressKey.fromParts(roadNm, roadNmBonbun, roadNmBubun);
        if (lawdCode.isEmpty() || roadPart.isEmpty()) {
            return List.of();
        }
        return byRoadKey(roadKey(lawdCode, roadPart)).stream().map(Candidate::id).distinct().toList();
    }

    /**
     * 법정동코드 10자리 + 정규화 단지명({@link ApartmentNameKey#of(String, String)})이 같은 후보 아파트 id(중복 없음, 오름차순).
     * 둘 중 하나라도 비면 빈 목록. 관리자 결손 묶음의 "같은 값의 아파트"가 쓴다({@link #roadCandidateIds}와 대칭, 매처와 같은 키).
     */
    public List<Long> nameCandidateIds(String legalDongCode, String normalizedName) {
        String legalDong = trim(legalDongCode);
        String name = trim(normalizedName);
        if (legalDong.isEmpty() || name.isEmpty()) {
            return List.of();
        }
        return byNameKey(nameKey(legalDong, name)).stream().map(Candidate::id).distinct().toList();
    }

    List<Candidate> byRoadKey(String key) {
        return roadIndex.getOrDefault(key, List.of());
    }

    List<Candidate> byNameKey(String key) {
        return nameIndex.getOrDefault(key, List.of());
    }

    List<Candidate> byLegalDong(String legalDongCode) {
        return legalDongIndex.getOrDefault(legalDongCode, List.of());
    }

    public int apartmentCount() {
        return apartmentCount;
    }

    /** 인덱스에 넣은 병합 흡수 별칭 수(S15P31F104-238). */
    public int aliasCount() {
        return aliasCount;
    }

    /** 살아 있는 수동 규칙 수. */
    public int ruleCount() {
        return manualRules.size();
    }

    /** 지운 규칙(자동 매칭 금지 표시) 수. 같은 키·같은 아파트로 여러 번 지운 규칙은 1건으로 센다. */
    public int deletedRuleCount() {
        return deletedRules.values().stream().mapToInt(Set::size).sum();
    }

    private static Map<String, List<Candidate>> freeze(Map<String, List<Candidate>> index) {
        return index.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey,
                entry -> List.copyOf(entry.getValue())
        ));
    }

    static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /** {@code apartment}에서 매칭에 필요한 컬럼. */
    public record ApartmentRow(
            long id,
            String name,
            String address,
            String dongName,
            String legalDongCode,
            String districtCode
    ) {
    }

    /**
     * {@code apartment_match_rule} 1행. {@code aptDong}이 빈 문자열이면 단지 전체 규칙이다.
     *
     * @param deleted {@code deleted_at IS NOT NULL}(지운 규칙). 수동 매칭에 쓰지 않고 자동 매칭 금지 표시로만 쓴다
     */
    public record MatchRuleRow(String aptSeq, String aptDong, long apartmentId, boolean deleted) {

        /** 살아 있는 규칙. */
        public MatchRuleRow(String aptSeq, String aptDong, long apartmentId) {
            this(aptSeq, aptDong, apartmentId, false);
        }
    }

    /** 인덱스 항목. {@code nameKey}는 {@link ApartmentNameKey#of(String, String)} 결과다. */
    record Candidate(long id, String nameKey) {
    }

    private record RuleKey(String aptSeq, String aptDong) {
    }
}
