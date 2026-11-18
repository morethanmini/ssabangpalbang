package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 재연결 미리보기·실행 요청(S15P31F104-226). 범위는 aptSeq(+동)·계약월이고, 목표는 규칙 적용·수정·해제 또는 재판정이다.
 * 목표별 필수 값 조합은 서버가 다시 검사한다({@code 400 RELINK_SCOPE_INVALID}).
 */
public record RelinkRequest(
        @Schema(description = "국토부 실거래 단지 일련번호 aptSeq(20자 이하)", example = "11680-4220")
        @NotBlank(message = "aptSeq를 입력해 주세요.")
        @Size(max = 20, message = "aptSeq는 20자 이하여야 합니다.")
        String aptSeq,

        @Schema(description = "동(aptDong, 30자 이하). 생략하거나 빈 문자열이면 단지 전체", example = "", nullable = true)
        @Size(max = 30, message = "aptDong은 30자 이하여야 합니다.")
        String aptDong,

        @Schema(description = "계약월 시작 yyyyMM(포함, REMATCH만). 생략하면 처음부터. 규칙 적용·수정·해제에 보내면 400", example = "202401", nullable = true)
        @Pattern(regexp = "[0-9]{4}(0[1-9]|1[0-2])", message = "fromYm은 yyyyMM 형식이어야 합니다.")
        String fromYm,

        @Schema(description = "계약월 끝 yyyyMM(포함, REMATCH만). 생략하면 끝까지. 규칙 적용·수정·해제에 보내면 400", example = "202612", nullable = true)
        @Pattern(regexp = "[0-9]{4}(0[1-9]|1[0-2])", message = "toYm은 yyyyMM 형식이어야 합니다.")
        String toYm,

        @Schema(description = "목표")
        @NotNull(message = "재연결 목표를 입력해 주세요.")
        @Valid
        Target target,

        @Schema(description = "사유(1~500자)", example = "개포자이르네 거래가 개포자이아파트에 부분일치로 붙어 있어 수동 연결합니다.")
        @NotBlank(message = "재연결 사유를 입력해 주세요.")
        @Size(max = 500, message = "사유는 500자 이하여야 합니다.")
        String reason
) {

    /**
     * @param type        {@code RULE_APPLY}(apartmentId), {@code RULE_UPDATE}(ruleId, apartmentId), {@code RULE_RELEASE}(ruleId),
     *                    {@code REMATCH}(값 없음)
     * @param apartmentId 연결할 아파트 ID
     * @param ruleId      수정·해제할 수동 매칭 규칙 ID
     */
    public record Target(
            @Schema(description = "RULE_APPLY, RULE_UPDATE, RULE_RELEASE, REMATCH", example = "RULE_APPLY")
            @NotBlank(message = "재연결 목표 종류를 입력해 주세요.")
            String type,

            @Schema(description = "연결할 아파트 ID(RULE_APPLY·RULE_UPDATE)", example = "3382", nullable = true)
            @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.")
            Long apartmentId,

            @Schema(description = "수정·해제할 규칙 ID(RULE_UPDATE·RULE_RELEASE)", example = "17", nullable = true)
            @Min(value = 1, message = "규칙 ID는 1 이상이어야 합니다.")
            Long ruleId
    ) {
    }
}
