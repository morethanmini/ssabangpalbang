package com.ssafy.ssabangpalbang.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** S15P31F104-289 리포트 생성 전 내 기록 공개 미리 동의. */
public record PublicationConsentRequest(
        @Schema(description = "true면 리포트가 만들어질 때 내 기록 공개에 동의한 것으로 본다") @NotNull Boolean consented
) {
}
