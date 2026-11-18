package com.ssafy.ssabangpalbang.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ReportPublicationPhotoApprovalRequest(
        @Schema(description = "검토한 비식별 사본 ID(공개 전 점검의 myPhotos[].derivativeId)")
        @NotNull @Positive Long derivativeId
) {
}
