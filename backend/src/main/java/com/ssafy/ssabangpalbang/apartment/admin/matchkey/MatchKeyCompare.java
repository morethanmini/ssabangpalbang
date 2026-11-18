package com.ssafy.ssabangpalbang.apartment.admin.matchkey;

import com.ssafy.ssabangpalbang.batch.matching.MatchResult;

import java.util.List;
import java.util.Objects;

/**
 * 미매칭 결손 묶음의 대표 원문 기준 값과, 지금 매처 스냅샷(아파트 + 흡수 별칭 + 수동 규칙)으로 본 같은 값의 아파트·현재 판정
 * (S15P31F104-225·227 후속). 저장된 결손 사유는 "그때" 판정이고 {@code verdict}는 "지금" 판정이다.
 *
 * @param source               대표 원문의 기준 값
 * @param sourceVariantCount   묶음 결손의 서로 다른 (도로명 키, 법정동 키, 단지명 키) 조합 수(1 이상)
 * @param sameRoadApartmentIds 도로명 키가 같은 아파트 id(흡수 별칭 포함, 오름차순·중복 없음). 원문 도로명 키가 없으면 빈 목록
 * @param sameNameApartmentIds 법정동 + 단지명 키가 같은 아파트 id(같은 규칙). 둘 중 하나라도 없으면 빈 목록
 * @param verdict              대표 원문을 지금 스냅샷으로 다시 판정한 결과
 */
public record MatchKeyCompare(
        MatchKeySet source,
        int sourceVariantCount,
        List<Long> sameRoadApartmentIds,
        List<Long> sameNameApartmentIds,
        Verdict verdict
) {

    public MatchKeyCompare {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(verdict, "verdict");
        sameRoadApartmentIds = sameRoadApartmentIds == null ? List.of() : List.copyOf(sameRoadApartmentIds);
        sameNameApartmentIds = sameNameApartmentIds == null ? List.of() : List.copyOf(sameNameApartmentIds);
    }

    /**
     * @param matched               지금 판정이 연결이면 true
     * @param matchMethod           연결일 때 MANUAL_RULE·ROAD_ADDRESS·NAME
     * @param apartmentId           연결일 때 아파트 id
     * @param reasonCode            미매칭일 때 사유(APARTMENT_NOT_FOUND·AMBIGUOUS_MATCH·REVIEW_REQUIRED·INVALID_FIELD)
     * @param candidateApartmentIds 미매칭의 후보 id(최대 5, 매처 그대로). 연결이면 빈 목록
     */
    public record Verdict(
            boolean matched,
            String matchMethod,
            Long apartmentId,
            String reasonCode,
            List<Long> candidateApartmentIds
    ) {

        public Verdict {
            candidateApartmentIds = candidateApartmentIds == null ? List.of() : List.copyOf(candidateApartmentIds);
        }

        public static Verdict of(MatchResult result) {
            Objects.requireNonNull(result, "result");
            if (result instanceof MatchResult.Matched matched) {
                return new Verdict(true, matched.method().name(), matched.apartmentId(), null, List.of());
            }
            MatchResult.Unmatched unmatched = (MatchResult.Unmatched) result;
            return new Verdict(false, null, null, unmatched.reasonCode().name(), unmatched.candidateIds());
        }
    }
}
