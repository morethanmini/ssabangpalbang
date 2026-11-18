package com.ssafy.ssabangpalbang.loan.domain.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 내집마련 디딤돌대출 규칙 버전. 값은 마이홈포털 공식 상품 안내 원문에서 확인한 것만 둔다.
 * 한도는 매매계약일로 구분되는 버전을 모두 보관한다(정책 변경 전 버전을 지우지 않는다).
 */
public record DidimdolRules(
        RuleSource source,
        int adultAge,
        int singleHouseholdMinAge,
        long baseIncomeCapWon,
        long firstTimeOrMultiChildIncomeCapWon,
        long newlywedIncomeCapWon,
        long maxNetAssetWon,
        String netAssetBasis,
        HouseCaps generalHouse,
        HouseCaps singleHouse,
        String singleHouseLimitDescription,
        List<LimitVersion> limitVersions,
        String ltvDtiDescription,
        List<String> institutionReviews,
        String finalReviewNotice
) {

    public DidimdolRules {
        limitVersions = List.copyOf(limitVersions);
        institutionReviews = List.copyOf(institutionReviews);
    }

    /**
     * 주택 기준. {@code eupMyeonMaxAreaM2}는 수도권 밖 도시지역이 아닌 읍·면 지역의 면적 상한이다.
     * {@code relaxedMaxPriceWon}은 신혼·2자녀 이상 가구의 평가액 상한(없으면 null)이다.
     */
    public record HouseCaps(BigDecimal maxAreaM2, BigDecimal eupMyeonMaxAreaM2, long maxPriceWon, Long relaxedMaxPriceWon) {
    }

    /**
     * 매매계약일 구간별 한도 버전. 날짜 경계는 공식 안내 문구 그대로다(양 끝 포함, null은 열린 구간).
     */
    public record LimitVersion(
            String version,
            LocalDate contractedFrom,
            LocalDate contractedTo,
            long generalWon,
            long firstTimeBuyerWon,
            long newlywedOrMultiChildWon
    ) {

        public boolean covers(LocalDate contractDate) {
            return (contractedFrom == null || !contractDate.isBefore(contractedFrom))
                    && (contractedTo == null || !contractDate.isAfter(contractedTo));
        }
    }

    public Optional<LimitVersion> limitVersionFor(LocalDate contractDate) {
        return limitVersions.stream().filter(version -> version.covers(contractDate)).findFirst();
    }
}
