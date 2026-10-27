package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.apartment.dataload.support.RoadAddressKey;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.Candidate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 실거래 1건을 단지({@code apartment.id})에 연결한다. 상태가 없고 스냅샷만 읽으므로 매칭 중 DB를 조회하지 않는다.
 *
 * <p>순서: 수동 규칙(살아 있는 규칙) → 도로명 → 법정동+단지명 → 같은 법정동 단지명 부분일치. 한 단계에서 후보가 여럿이면
 * 정규화 단지명이 같은 후보만 남기고, 그래도 하나가 아니면 다음 단계로 넘어가지 않고
 * {@link GapReasonCode#AMBIGUOUS_MATCH}로 끝낸다(임의 후보를 고르지 않는다). 자동 매칭 결과가 그 거래 키의 지운 수동
 * 규칙이 가리키던 아파트면 {@link GapReasonCode#APARTMENT_NOT_FOUND}다. 규칙은 docs/BATCH_INGEST.md 9절.
 *
 * <p>부분일치 단계(match-v2, S15P31F104-226): 후보를 찾으면 후보가 1개여도 확정하지 않고
 * {@link GapReasonCode#REVIEW_REQUIRED}(후보 id)로 돌려준다. 부분일치는 다른 단지를 붙이는 경우가 있어(예: 개포자이르네 ↔
 * 개포자이아파트) 관리자 확인 전에는 저장·노출하지 않는다. 관리자가 확정하면 수동 규칙({@link MatchMethod#MANUAL_RULE})이 된다.
 * {@link MatchMethod#NAME_PARTIAL}은 match-v1로 저장된 행 호환·이력용으로만 남는다.
 */
public final class ApartmentMatcher {

    /**
     * 매칭 규칙(단계·정규화)을 바꾸면 올린다. {@code matcher_version} 컬럼(20자)에 저장된다.
     * match-v2(S15P31F104-226): 부분일치를 저장하지 않고 {@link GapReasonCode#REVIEW_REQUIRED}로 보류한다.
     */
    public static final String MATCHER_VERSION = "match-v2";

    private static final Pattern FIVE_DIGITS = Pattern.compile("[0-9]{5}");
    private static final int MIN_PARTIAL_NAME_LENGTH = 2;

    private final ApartmentMatchSnapshot snapshot;

    public ApartmentMatcher(ApartmentMatchSnapshot snapshot) {
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    public MatchResult match(TradeMatchInput input) {
        Objects.requireNonNull(input, "input");
        String sggCd = ApartmentMatchSnapshot.trim(input.sggCd());
        String umdCd = ApartmentMatchSnapshot.trim(input.umdCd());
        if (!FIVE_DIGITS.matcher(sggCd).matches() || !FIVE_DIGITS.matcher(umdCd).matches()) {
            return unmatched(
                    GapReasonCode.INVALID_FIELD,
                    "sggCd·umdCd는 5자리 숫자여야 합니다(sggCd=" + input.sggCd() + ", umdCd=" + input.umdCd() + ")",
                    List.of()
            );
        }

        List<String> triedKeys = new ArrayList<>();

        String aptSeq = ApartmentMatchSnapshot.trim(input.aptSeq());
        Set<Long> blocked = Set.of();
        if (!aptSeq.isEmpty()) {
            String aptDong = ApartmentMatchSnapshot.trim(input.aptDong());
            triedKeys.add("rule=" + aptSeq + "|" + aptDong);
            Long ruleApartmentId = snapshot.manualRule(aptSeq, aptDong);
            if (ruleApartmentId == null && !aptDong.isEmpty()) {
                ruleApartmentId = snapshot.manualRule(aptSeq, "");
            }
            if (ruleApartmentId != null) {
                return matched(ruleApartmentId, MatchMethod.MANUAL_RULE);
            }
            blocked = deletedRuleApartments(aptSeq, aptDong);
        }

        String tradeNameKey = ApartmentNameKey.of(input.aptNm(), input.umdNm());

        String roadPart = RoadAddressKey.fromParts(input.roadNm(), input.roadNmBonbun(), input.roadNmBubun());
        if (!roadPart.isEmpty()) {
            String roadKey = ApartmentMatchSnapshot.roadKey(sggCd, roadPart);
            triedKeys.add("road=" + roadKey);
            MatchResult result = resolve(
                    snapshot.byRoadKey(roadKey), tradeNameKey, MatchMethod.ROAD_ADDRESS, triedKeys
            );
            if (result != null) {
                return blockDeletedRuleTarget(result, blocked, triedKeys);
            }
        }

        String legalDongCode = sggCd + umdCd;
        if (!tradeNameKey.isEmpty()) {
            String nameKey = ApartmentMatchSnapshot.nameKey(legalDongCode, tradeNameKey);
            triedKeys.add("name=" + nameKey);
            MatchResult result = resolve(snapshot.byNameKey(nameKey), tradeNameKey, MatchMethod.NAME, triedKeys);
            if (result != null) {
                return blockDeletedRuleTarget(result, blocked, triedKeys);
            }
        }

        if (tradeNameKey.length() >= MIN_PARTIAL_NAME_LENGTH) {
            triedKeys.add("partial=" + ApartmentMatchSnapshot.nameKey(legalDongCode, tradeNameKey));
            List<Candidate> partial = snapshot.byLegalDong(legalDongCode).stream()
                    .filter(candidate -> partiallyMatches(candidate.nameKey(), tradeNameKey))
                    .toList();
            if (!partial.isEmpty()) {
                return reviewRequired(distinctIds(partial), blocked, tradeNameKey, triedKeys);
            }
        }

        return unmatched(
                GapReasonCode.APARTMENT_NOT_FOUND,
                "모든 단계에서 단지를 찾지 못했습니다. keys=" + triedKeys,
                List.of()
        );
    }

    /**
     * 거래 키 {@code (aptSeq, aptDong)}과 {@code (aptSeq, '')}의 지운 규칙이 가리키던 아파트를 모두 모은다(동 키 → 단지 전체 키
     * 순서로 보지만 금지는 합집합이다). 지운 규칙은 "이 aptSeq(+동) 거래를 그 아파트에 자동 매칭하지 않는다"는 표시다.
     */
    private Set<Long> deletedRuleApartments(String aptSeq, String aptDong) {
        Set<Long> byDong = snapshot.deletedRuleApartments(aptSeq, aptDong);
        if (aptDong.isEmpty()) {
            return byDong;
        }
        Set<Long> byComplex = snapshot.deletedRuleApartments(aptSeq, "");
        if (byComplex.isEmpty()) {
            return byDong;
        }
        if (byDong.isEmpty()) {
            return byComplex;
        }
        Set<Long> union = new HashSet<>(byDong);
        union.addAll(byComplex);
        return union;
    }

    /**
     * 자동 매칭(도로명·단지명) 결과가 지운 규칙의 아파트면 미매칭({@code APARTMENT_NOT_FOUND})으로 바꾼다
     * (2026-10-21 사용자 결정 D2). 다른 아파트로의 자동 매칭과 AMBIGUOUS_MATCH는 그대로 둔다.
     */
    private static MatchResult blockDeletedRuleTarget(MatchResult result, Set<Long> blocked, List<String> triedKeys) {
        if (blocked.isEmpty() || !(result instanceof MatchResult.Matched matched)
                || !blocked.contains(matched.apartmentId())) {
            return result;
        }
        return unmatched(
                GapReasonCode.APARTMENT_NOT_FOUND,
                "삭제된 수동 매칭 규칙의 단지라 자동 매칭하지 않습니다. stage=" + matched.method()
                        + ", apartmentId=" + matched.apartmentId() + ", keys=" + triedKeys,
                List.of()
        );
    }

    /**
     * 부분일치 후보(match-v2): 지운 규칙의 아파트를 뺀 후보가 있으면 {@code REVIEW_REQUIRED}(후보 id 오름차순), 모두 지운 규칙의
     * 아파트면 {@code APARTMENT_NOT_FOUND}(D2와 같은 문구). 후보 수와 관계없이 확정하지 않는다.
     */
    private static MatchResult reviewRequired(
            List<Long> candidateIds,
            Set<Long> blocked,
            String tradeNameKey,
            List<String> triedKeys
    ) {
        List<Long> allowed = candidateIds.stream().filter(id -> !blocked.contains(id)).toList();
        if (allowed.isEmpty()) {
            return unmatched(
                    GapReasonCode.APARTMENT_NOT_FOUND,
                    "삭제된 수동 매칭 규칙의 단지라 자동 매칭하지 않습니다. stage=" + MatchMethod.NAME_PARTIAL
                            + ", apartmentId=" + candidateIds.stream().map(String::valueOf)
                            .collect(Collectors.joining(","))
                            + ", keys=" + triedKeys,
                    List.of()
            );
        }
        return unmatched(
                GapReasonCode.REVIEW_REQUIRED,
                "stage=" + MatchMethod.NAME_PARTIAL + ", candidates=" + allowed.size()
                        + ", nameKey=" + tradeNameKey + ", keys=" + triedKeys,
                allowed
        );
    }

    /**
     * 수동 규칙만으로 판정한다(S15P31F104-226 재연결 엔진: 저장 거래의 {@code apt_seq}·{@code apt_dong}만 있으면 원문 없이 판정할 수 있다).
     * 살아 있는 동 규칙 → 단지 전체 규칙 순서는 {@link #match}와 같다. 규칙이 없으면 null(자동 매칭 단계가 필요하다).
     */
    public MatchResult.Matched matchByRule(String aptSeq, String aptDong) {
        String seq = ApartmentMatchSnapshot.trim(aptSeq);
        if (seq.isEmpty()) {
            return null;
        }
        String dong = ApartmentMatchSnapshot.trim(aptDong);
        Long ruleApartmentId = snapshot.manualRule(seq, dong);
        if (ruleApartmentId == null && !dong.isEmpty()) {
            ruleApartmentId = snapshot.manualRule(seq, "");
        }
        return ruleApartmentId == null
                ? null
                : new MatchResult.Matched(ruleApartmentId, MatchMethod.MANUAL_RULE, MATCHER_VERSION);
    }

    /** 이 매처가 쓰는 스냅샷(검수 조회의 도로명 후보 수 계산 등, S15P31F104-226). */
    public ApartmentMatchSnapshot snapshot() {
        return snapshot;
    }

    /**
     * 후보가 없으면 null(다음 단계로). 하나로 확정하면 Matched, 확정하지 못하면 AMBIGUOUS_MATCH. 후보 수는 아파트 id 기준이다
     * (병합 아파트는 흡수 별칭 때문에 같은 id가 이름키를 달리해 여러 번 있을 수 있다, S15P31F104-238).
     */
    private MatchResult resolve(
            List<Candidate> candidates,
            String tradeNameKey,
            MatchMethod method,
            List<String> triedKeys
    ) {
        if (candidates.isEmpty()) {
            return null;
        }
        List<Long> ids = distinctIds(candidates);
        if (ids.size() == 1) {
            return matched(ids.get(0), method);
        }
        List<Long> sameName = tradeNameKey.isEmpty()
                ? List.of()
                : distinctIds(candidates.stream().filter(candidate -> candidate.nameKey().equals(tradeNameKey)).toList());
        if (sameName.size() == 1) {
            return matched(sameName.get(0), method);
        }
        return unmatched(
                GapReasonCode.AMBIGUOUS_MATCH,
                "stage=" + method + ", candidates=" + ids.size() + ", sameName=" + sameName.size()
                        + ", nameKey=" + tradeNameKey + ", keys=" + triedKeys,
                ids
        );
    }

    private static List<Long> distinctIds(List<Candidate> candidates) {
        return candidates.stream().map(Candidate::id).distinct().toList();
    }

    private static boolean partiallyMatches(String apartmentNameKey, String tradeNameKey) {
        return apartmentNameKey.length() >= MIN_PARTIAL_NAME_LENGTH
                && (apartmentNameKey.contains(tradeNameKey) || tradeNameKey.contains(apartmentNameKey));
    }

    private static MatchResult matched(long apartmentId, MatchMethod method) {
        return new MatchResult.Matched(apartmentId, method, MATCHER_VERSION);
    }

    private static MatchResult unmatched(GapReasonCode reasonCode, String detail, List<Long> candidateIds) {
        return new MatchResult.Unmatched(reasonCode, detail, candidateIds, MATCHER_VERSION);
    }
}
