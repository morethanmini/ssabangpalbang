package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

/** FE-004 작성자 본인의 원본·최신 사본 비교. 원본 URL은 작성자에게만 주며 공개 경로에는 쓰지 않는다. */
public record ReportPhotoReviewResponse(
        Long fieldRecordId,
        @Schema(description = "최신 사본 ID. 사본 작업이 아직 없으면 null") Long derivativeId,
        @Schema(description = "최신 사본 버전. 사본이 없으면 null") Integer derivativeVersion,
        @Schema(description = "PENDING·READY·REVIEW_REQUIRED·FAILED, 사본이 없으면 null") FileDerivativeStatus derivativeStatus,
        @Schema(description = "원본 URL(짧게 유효). 스터디장 본인이 찍은 사진일 때만 있고, 다른 사람 사진은 null", nullable = true) String originalUrl,
        Instant originalUrlExpiresAt,
        @Schema(description = "사본 URL. READY·REVIEW_REQUIRED일 때만 있음") String copyUrl,
        Instant copyUrlExpiresAt,
        @Schema(description = "이 사본에 추가 가림을 요청할 수 있는지(READY·REVIEW_REQUIRED)") boolean redactable,
        @Schema(description = "자동으로 가린 상자(사본 픽셀 기준). 자동 가리기 사본이 아니면(추가 가림 뒤 등) 빈 목록")
        List<DetectedBox> detectedBoxes,
        @Schema(description = "최신 사본이 가리기 취소로 만든 것이면 그 결과. 아니면 null") ReleaseState release
) {

    public record DetectedBox(
            @Schema(description = "FACE 또는 PLATE") String kind,
            @Schema(description = "같은 kind 안의 순서. 가리기 취소 요청에 그대로 쓴다") int index,
            @Schema(description = "[x, y, width, height]") List<Integer> box,
            @Schema(description = "가리기 취소를 요청할 수 있는 상자인지") boolean releasable
    ) {
    }

    public record ReleaseState(
            @Schema(description = "GPU가 아직 처리 중이면 true") boolean pending,
            @Schema(description = "처리에 실패해 원래대로 다시 가렸으면 true") boolean failed,
            @Schema(description = "요청한 상자별 결과. 처리 중이거나 실패면 빈 목록") List<ReleaseResult> results
    ) {
    }

    public record ReleaseResult(
            String kind,
            List<Integer> box,
            @Schema(description = "가리기를 풀었으면 true, 사람 얼굴·번호판일 수 있어 계속 가렸으면 false") boolean released,
            @Schema(description = "풀지 못한 이유 코드(예: LIKELY_FACE). 없을 수 있음") String reason
    ) {
    }
}
