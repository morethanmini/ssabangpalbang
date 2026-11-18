package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import java.time.OffsetDateTime;

/**
 * 연결 검수 저장 결과(S15P31F104-226). 확인 당시 근거(매처 버전·적용 규칙 id·aptSeq 원문 최대 id)를 함께 돌려준다.
 */
public record LinkReviewResponse(
        String aptSeq,
        String aptDong,
        long apartmentId,
        String status,
        String reviewedBy,
        OffsetDateTime reviewedAt,
        String note,
        String basisMatcherVersion,
        Long basisRuleId,
        Long basisSourceMaxId
) {
}
