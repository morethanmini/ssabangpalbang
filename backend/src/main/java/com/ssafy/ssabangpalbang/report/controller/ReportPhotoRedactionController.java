package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoRedactionRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoReleaseRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoReviewResponse;
import com.ssafy.ssabangpalbang.report.service.ReportPhotoRedactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** FE-004 공개 전 마스킹 수동 보완. 사진 작성자 본인이 원본·사본을 비교하고 놓친 영역을 더 가린다. */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "리포트 공개본", description = "BE-011 동의·비식별 사본 승인·텍스트 점검을 통과한 공개본 생성·조회, BE-012 철회")
public class ReportPhotoRedactionController {

    private final ReportPhotoRedactionService service;

    @GetMapping("/api/v1/reports/{reportId}/publication/photos/{fieldRecordId}/review")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 사진 원본·공개 사본 비교",
            description = "사진 작성자 본인만(아니면 403). 완료된 리포트여야 합니다(아니면 409). 원본 URL과 최신 사본 URL(READY·REVIEW_REQUIRED일 때만)을 "
                    + "돌려줍니다. 원본 URL은 작성자 확인용이며 공개 경로에는 쓰지 않습니다.")
    public ApiResponse<ReportPhotoReviewResponse> review(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @PathVariable @Positive Long fieldRecordId
    ) {
        return ApiResponse.success(Code.REVIEW_SUCCESS, service.review(member.memberId(), reportId, fieldRecordId));
    }

    @PostMapping("/api/v1/reports/{reportId}/publication/photos/{fieldRecordId}/redactions")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 사진 추가 가림",
            description = "사진 작성자 본인만. baseDerivativeId는 지금 보고 있는 최신 사본이며, 그사이 새 사본이 생겼거나 사본이 READY·REVIEW_REQUIRED가 "
                    + "아니면 409 MEDIA_DERIVATIVE_STATE_CONFLICT입니다. boxes(사본 픽셀 기준, 최대 20개)를 검은색으로 칠한 다음 버전 사본(READY)을 "
                    + "만들고, 이전 사본 승인을 지웁니다. 새 사본은 다시 승인해야 공개에 들어가며, 이전 사본이 공개 중이었으면 공개본을 내립니다. "
                    + "boxes를 비우면 REVIEW_REQUIRED 사본을 '가릴 곳 없음'으로 확인해 READY로 바꿉니다(READY 사본에서 비우면 400).")
    public ApiResponse<ReportPhotoRedactionResponse> redact(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @PathVariable @Positive Long fieldRecordId,
            @Valid @RequestBody ReportPhotoRedactionRequest request
    ) {
        return ApiResponse.success(
                Code.REDACT_SUCCESS,
                service.redact(member.memberId(), reportId, fieldRecordId, request)
        );
    }

    @PostMapping("/api/v1/reports/{reportId}/publication/photos/{fieldRecordId}/releases")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "잘못 가린 부분 가리기 취소",
            description = "사진 작성자 본인만. review의 detectedBoxes 중 releasable=true인 상자(kind·index, 최대 20개)를 고르면 "
                    + "원본에서 다시 가리는 작업(PENDING 사본)을 만듭니다. GPU가 사람 얼굴·번호판일 수 있다고 보면 그 상자는 계속 가립니다. "
                    + "결과는 review의 release로 확인합니다(처리 중 pending=true). 이전 사본 승인은 지우므로 새 사본을 다시 승인해야 공개됩니다. "
                    + "baseDerivativeId가 최신이 아니거나 자동 가리기 사본이 아니면 409 MEDIA_DERIVATIVE_STATE_CONFLICT, "
                    + "공개 중인 사진이면 409 REPORT_PHOTO_RELEASE_PUBLISHED, 풀 수 없는 상자면 400입니다.")
    public ApiResponse<ReportPhotoRedactionResponse> release(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @PathVariable @Positive Long fieldRecordId,
            @Valid @RequestBody ReportPhotoReleaseRequest request
    ) {
        return ApiResponse.success(
                Code.RELEASE_SUCCESS,
                service.release(member.memberId(), reportId, fieldRecordId, request)
        );
    }

    private enum Code implements ResponseCode {
        REVIEW_SUCCESS("REPORT_PUBLICATION_PHOTO_REVIEW_SUCCESS", "사진 원본과 공개 사본을 조회했습니다."),
        REDACT_SUCCESS("REPORT_PUBLICATION_PHOTO_REDACT_SUCCESS", "사진 공개 사본을 다시 만들었습니다."),
        RELEASE_SUCCESS("REPORT_PUBLICATION_PHOTO_RELEASE_REQUESTED", "가리기 취소를 요청했습니다.");

        private final String code;
        private final String message;

        Code(String code, String message) {
            this.code = code;
            this.message = message;
        }

        @Override
        public String getCode() {
            return code;
        }

        @Override
        public String getMessage() {
            return message;
        }
    }
}
