package com.ssafy.ssabangpalbang.visitreview.certification.dto;

import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 관리자 임장 인증 보정 요청(PM-025 #8). 사유는 필수이며 개인정보를 쓰지 않는다. */
public record AdminVisitCertificationOverrideRequest(
        @Schema(description = "회원 ID", example = "12") @NotNull @Positive Long memberId,
        @Schema(description = "아파트 ID", example = "3") @NotNull @Positive Long apartmentId,
        @Schema(description = "GRANT(인정) · REVOKE(회수) · CLEAR(보정 해제, 실제 참여 기록으로 판정)", example = "GRANT")
        @NotNull VisitCertificationAction action,
        @Schema(description = "보정 사유(1~500자, 개인정보 금지)", example = "GPS 오차로 참여가 기록되지 않음 — 스터디장 확인")
        @NotBlank @Size(max = 500) String reason
) {
}
