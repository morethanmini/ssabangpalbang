package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** FE-004 추가 가림 결과. 새 사본은 공개 승인이 없으므로 작성자가 다시 승인해야 공개에 들어간다. */
public record ReportPhotoRedactionResponse(
        @Schema(description = "가린 결과 사본 ID(가릴 곳 없음 확인이면 기존 사본 ID)") Long derivativeId,
        Integer derivativeVersion,
        FileDerivativeStatus derivativeStatus,
        @Schema(description = "이 사진이 들어 있던 공개본을 내렸는지") boolean publicationWithdrawn
) {
}
