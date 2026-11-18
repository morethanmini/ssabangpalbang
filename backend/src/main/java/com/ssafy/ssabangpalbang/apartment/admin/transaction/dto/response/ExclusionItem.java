package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import java.time.OffsetDateTime;

/**
 * 결손 제외 규칙 1건(S15P31F104-207). {@code scope=TRANSACTION}이면 {@code gapKey}만, {@code COMPLEX}면 {@code aptSeq}·{@code aptDong}만
 * 값이 있다.
 *
 * @param createdBy   {@code ADMIN:{관리자 계정 id}}
 * @param ignoredGaps 이 규칙으로 지금 IGNORED인 결손 수
 */
public record ExclusionItem(
        long id,
        String scope,
        String gapKey,
        String aptSeq,
        String aptDong,
        String reason,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime deletedAt,
        String deletedBy,
        int ignoredGaps
) {
}
