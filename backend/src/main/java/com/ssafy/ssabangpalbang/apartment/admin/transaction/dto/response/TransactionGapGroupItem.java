package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeyCompare;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * PENDING 실거래 결손 묶음 1개(같은 payload {@code aptSeq}, S15P31F104-207). 값은 결손 payload(API 원문) 기준이다.
 *
 * @param aptNames               단지명 표기(원문 그대로, 많이 나온 순, 최대 10개)
 * @param sigunguCodes           시군구 코드({@code sggCd})
 * @param legalDongs             법정동(코드 = sggCd+umdCd 10자리, 이름 = umdNm)
 * @param roadAddresses          도로명 주소 표기(도로명 + 본번[-부번], 선행 0 제거)
 * @param jibuns                 지번(원문, 207 이후 수집분만 있다)
 * @param buildYears             건축연도(원문, 207 이후 수집분만 있다)
 * @param countsByDong           동(aptDong) → 건수. 동이 없으면 키 {@code ""}
 * @param countsByMonth          계약월(yyyyMM) → 건수
 * @param countsByReason         사유 → 건수
 * @param candidateApartmentIds  매처가 확정하지 못한 후보 아파트 id 합집합(AMBIGUOUS_MATCH, REVIEW_REQUIRED)
 * @param candidateWarnings      후보 아파트마다 원문과 비교한 경고(D5, {@code candidateApartmentIds} 순서). 그 후보를 가진 결손 원문마다
 *                               계산한 경고의 합집합
 * @param activeRules            이 aptSeq의 살아 있는 수동 매칭 규칙
 * @param storedTransactionCount 이 aptSeq로 이미 저장된 실거래 수
 * @param linkedApartments       저장된 실거래가 연결된 아파트(많은 순)
 * @param matchKeyCompare        대표 원문의 매칭 기준 값과 지금 스냅샷으로 본 같은 값의 아파트·현재 판정(S15P31F104-227 후속).
 *                               묶음에 읽을 수 있는 payload가 없으면 null
 */
public record TransactionGapGroupItem(
        String aptSeq,
        int pendingGapCount,
        OffsetDateTime lastSeenAt,
        List<String> aptNames,
        List<String> sigunguCodes,
        List<LegalDong> legalDongs,
        List<String> roadAddresses,
        List<String> jibuns,
        List<String> buildYears,
        Map<String, Integer> countsByDong,
        Map<String, Integer> countsByMonth,
        Map<String, Integer> countsByReason,
        List<Long> candidateApartmentIds,
        List<CandidateWarning> candidateWarnings,
        List<ActiveRule> activeRules,
        int storedTransactionCount,
        List<LinkedApartment> linkedApartments,
        MatchKeyCompare matchKeyCompare
) {

    public record LegalDong(String code, String name) {
    }

    /** @param aptDong 빈 문자열이면 단지 전체 규칙 */
    public record ActiveRule(long ruleId, String aptDong, long apartmentId, String apartmentName) {
    }

    public record LinkedApartment(long apartmentId, String name, int transactionCount) {
    }
}
