package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateMatchedBy;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateVerdict;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 수동 등록 전 중복 확인 결과. 등록 API가 409로 거절할 때도 같은 값을 오류 응답 {@code data}에 담는다.
 *
 * @param candidates       같은 시군구의 기존 단지 후보(K-apt·수동, apartment id 오름차순)
 * @param kaptLoadFailures K-apt 목록에는 있는데 기본정보·좌표 적재에 실패한 PENDING 결손(결손 id 오름차순)
 * @param matchingWarning  {@code DUPLICATE_SUSPECTED}일 때 이 단지를 별개로 등록({@code confirmDistinct=true})하면 다음 수집에서 매칭이
 *                         바뀔 수 있는 저장 거래 경고(2026-10-26 D1). 그 밖의 판정이거나 바뀔 거래가 없으면 null
 */
public record ApartmentDuplicateCheckResponse(
        DuplicateVerdict verdict,
        List<Candidate> candidates,
        List<KaptLoadFailure> kaptLoadFailures,
        MatchingImpactWarning matchingWarning
) {

    public ApartmentDuplicateCheckResponse {
        candidates = List.copyOf(candidates);
        kaptLoadFailures = List.copyOf(kaptLoadFailures);
    }

    public static ApartmentDuplicateCheckResponse of(List<Candidate> candidates, List<KaptLoadFailure> failures) {
        DuplicateVerdict verdict;
        if (!failures.isEmpty()) {
            verdict = DuplicateVerdict.KAPT_LOAD_FAILED;
        } else if (!candidates.isEmpty()) {
            verdict = DuplicateVerdict.DUPLICATE_SUSPECTED;
        } else {
            verdict = DuplicateVerdict.NO_CANDIDATE;
        }
        return new ApartmentDuplicateCheckResponse(verdict, candidates, failures, null);
    }

    public ApartmentDuplicateCheckResponse withMatchingWarning(MatchingImpactWarning warning) {
        return new ApartmentDuplicateCheckResponse(verdict, candidates, kaptLoadFailures, warning);
    }

    public List<Long> candidateIds() {
        return candidates.stream().map(Candidate::apartmentId).toList();
    }

    /** 오류 응답 {@code data}. 응답 본문과 같은 필드 이름을 쓴다. */
    public Map<String, Object> toErrorData() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("verdict", verdict);
        data.put("candidates", candidates);
        data.put("kaptLoadFailures", kaptLoadFailures);
        return data;
    }

    public record Candidate(
            Long apartmentId,
            String name,
            String address,
            ApartmentSource source,
            DuplicateMatchedBy matchedBy
    ) {
    }

    /**
     * @param reasonCode {@code BASIC_INFO_NOT_FOUND} 또는 {@code GEOCODING_FAILED}
     * @param gapId      {@code ingest_gap.id}
     */
    public record KaptLoadFailure(
            String kaptCode,
            String kaptName,
            String reasonCode,
            Long gapId
    ) {
    }
}
