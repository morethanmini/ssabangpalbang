package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 검수 대상 연결 1건(S15P31F104-226). 연결 = (aptSeq, aptDong, apartmentId). {@code aptDong}은 살아 있는 동 규칙이 있는 동이면 그
 * 동, 아니면 ''(단지 전체)다. 경고는 확인 필요 표시일 뿐 오매칭 확정이 아니다.
 *
 * @param transactionCount   저장 거래 수
 * @param matchMethods       거래의 매칭 방식(중복 없음, 사전순)
 * @param matcherVersions    거래의 매처 버전(중복 없음, 사전순)
 * @param sourceAvailable    모든 거래에 원문이 있으면 true
 * @param sourceMissingCount 원문이 없는 거래 수(재판정 시 건너뜀, 207 재수집 필요)
 * @param sourceSample       가장 최근 원문 1건(없으면 null)
 * @param warnings           차이 경고 코드
 * @param roadCandidateIds   원문 도로명 키 후보 아파트 id(원문·도로명이 없으면 빈 목록)
 * @param reviewStatus       UNREVIEWED, CONFIRMED, ON_HOLD, STALE(확인 근거가 바뀜)
 * @param activeRuleId       이 연결에 지금 적용되는 살아 있는 수동 규칙 id(동 규칙 → 단지 전체 규칙, 없으면 null)
 */
public record TransactionLinkItem(
        String aptSeq,
        String aptDong,
        Apartment apartment,
        int transactionCount,
        List<String> matchMethods,
        List<String> matcherVersions,
        boolean sourceAvailable,
        int sourceMissingCount,
        SourceSample sourceSample,
        List<String> warnings,
        List<Long> roadCandidateIds,
        String reviewStatus,
        String reviewedBy,
        OffsetDateTime reviewedAt,
        String reviewNote,
        Long activeRuleId
) {

    /**
     * @param address   아파트 주소(K-apt 도로명 또는 수동 입력)
     * @param matchKeys 매처가 비교하는 이 아파트 행의 기준 값. 224 상세 {@code matchKeys}와 같은 계산이다(목록 행 컬럼으로 계산, 추가 조회 없음)
     */
    public record Apartment(
            long id,
            String name,
            String address,
            String completionYearMonth,
            String legalDongCode,
            MatchKeySet matchKeys
    ) {
    }

    /**
     * @param sourceId      {@code transaction_source_record.id}
     * @param legalDongCode 원문 sggCd + umdCd
     * @param roadAddress   도로명 + 본번[-부번]
     * @param matchKeys     매처가 비교하는 이 원문의 기준 값(S15P31F104-227 후속)
     */
    public record SourceSample(
            long sourceId,
            String dedupKey,
            String aptNm,
            String umdNm,
            String legalDongCode,
            String roadAddress,
            String jibun,
            String buildYear,
            MatchKeySet matchKeys
    ) {
    }
}
