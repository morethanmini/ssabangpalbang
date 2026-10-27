package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import java.time.OffsetDateTime;

/**
 * 수동 매칭 규칙 1건(S15P31F104-207).
 *
 * @param aptDong   빈 문자열이면 단지 전체 규칙
 * @param createdBy 만든 관리자 계정(admin_account) id(운영 SQL로 넣은 규칙은 null)
 * @param deletedAt 삭제 시각(살아 있는 규칙은 null)
 */
public record MatchRuleItem(
        long id,
        String aptSeq,
        String aptDong,
        long apartmentId,
        String apartmentName,
        Long createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime deletedAt
) {
}
