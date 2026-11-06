package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/** FE-004 작성자 본인의 원본·최신 사본 비교. 원본 URL은 작성자에게만 주며 공개 경로에는 쓰지 않는다. */
public record ReportPhotoReviewResponse(
        Long fieldRecordId,
        @Schema(description = "최신 사본 ID. 사본 작업이 아직 없으면 null") Long derivativeId,
        @Schema(description = "최신 사본 버전. 사본이 없으면 null") Integer derivativeVersion,
        @Schema(description = "PENDING·READY·REVIEW_REQUIRED·FAILED, 사본이 없으면 null") FileDerivativeStatus derivativeStatus,
        @Schema(description = "작성자 확인용 원본 URL(짧게 유효)") String originalUrl,
        Instant originalUrlExpiresAt,
        @Schema(description = "사본 URL. READY·REVIEW_REQUIRED일 때만 있음") String copyUrl,
        Instant copyUrlExpiresAt,
        @Schema(description = "이 사본에 추가 가림을 요청할 수 있는지(READY·REVIEW_REQUIRED)") boolean redactable
) {
}
