package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptLinkDecision;

import java.time.OffsetDateTime;

/**
 * {@code apartment_kapt_link_decision} 1행.
 *
 * @param apartmentId CONVERTED면 전환한 apartment id, DISTINCT면 null
 * @param decidedBy   결정한 관리자 계정(admin_account) id
 */
public record KaptLinkDecisionResponse(
        String kaptCode,
        KaptLinkDecision decision,
        Long apartmentId,
        Long decidedBy,
        OffsetDateTime decidedAt,
        String note
) {
}
