package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPublicationPhotoApprovalRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationResponse;
import com.ssafy.ssabangpalbang.report.service.ReportPublicationService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** BE-011 리포트 공개본. 원본 리포트와 공개 버전 ID를 분리하고, 동의·사본 승인·텍스트 점검을 통과한 내용만 공개한다. */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "리포트 공개본", description = "BE-011 동의·비식별 사본 승인·텍스트 점검을 통과한 공개본 생성·조회")
public class ReportPublicationController {

    private final ReportPublicationService service;

    @GetMapping("/api/v1/reports/{reportId}/publication/preview")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개 전 점검",
            description = "임장 참여자·스터디장만. 저장하지 않고 동의 현황, 포함·제외될 사진, 공개를 막는 이유(blockers)를 돌려줍니다. "
                    + "myPhotos는 내가 찍은 사진의 최신 비식별 사본이며 READY일 때만 확인용 URL이 있습니다.")
    public ApiResponse<ReportPublicationPreviewResponse> preview(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId
    ) {
        return ApiResponse.success(Code.PREVIEW_SUCCESS, service.preview(member.memberId(), reportId));
    }

    @PutMapping("/api/v1/reports/{reportId}/publication/consent")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 기록 공개 동의",
            description = "임장 참여자 본인만. 기록을 남긴 작성자 전원이 동의해야 공개할 수 있습니다. 다시 보내도 같습니다.")
    public ApiResponse<Void> consent(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId
    ) {
        service.consent(member.memberId(), reportId);
        return ApiResponse.success(Code.CONSENT_SUCCESS);
    }

    @PutMapping("/api/v1/reports/{reportId}/publication/photos/{fieldRecordId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 사진 비식별 사본 승인",
            description = "사진 작성자 본인만. 최신 READY 사본만 승인할 수 있고(아니면 409), 재처리로 새 사본이 생기면 다시 승인해야 합니다.")
    public ApiResponse<Void> approvePhoto(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @PathVariable @Positive Long fieldRecordId,
            @Valid @RequestBody ReportPublicationPhotoApprovalRequest request
    ) {
        service.approvePhoto(member.memberId(), reportId, fieldRecordId, request.derivativeId());
        return ApiResponse.success(Code.PHOTO_APPROVE_SUCCESS);
    }

    @PostMapping("/api/v1/reports/{reportId}/publication")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개본 만들기",
            description = "스터디장만. 미동의 작성자(409 REPORT_PUBLICATION_CONSENT_MISSING)나 개인정보 확인 필요 문장"
                    + "(409 REPORT_PUBLICATION_TEXT_RISK)이 있으면 공개하지 않습니다. 승인되지 않은 사진은 빼고 excludedPhotos에 사유별로 셉니다. "
                    + "이미 공개 중이면 새로 만들지 않고 그 공개본을 돌려줍니다.")
    public ApiResponse<ReportPublicationResponse> publish(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId
    ) {
        return ApiResponse.success(Code.PUBLISH_SUCCESS, service.publish(member.memberId(), reportId));
    }

    @GetMapping("/api/v1/report-publications/{publicationId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개본 조회",
            description = "로그인 회원 누구나. 공개 전용 필드만 있고 원본 메모·STT·원본 사진·작성자 계정은 없습니다. "
                    + "공개 뒤 사본이 내려가면 그 사진은 빠지고 excludedPhotos에 UNAVAILABLE로 셉니다.")
    public ApiResponse<ReportPublicationResponse> get(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long publicationId
    ) {
        return ApiResponse.success(Code.GET_SUCCESS, service.get(member.memberId(), publicationId));
    }

    private enum Code implements ResponseCode {
        PREVIEW_SUCCESS("REPORT_PUBLICATION_PREVIEW_SUCCESS", "공개 전 점검 결과를 조회했습니다."),
        CONSENT_SUCCESS("REPORT_PUBLICATION_CONSENT_SUCCESS", "공개에 동의했습니다."),
        PHOTO_APPROVE_SUCCESS("REPORT_PUBLICATION_PHOTO_APPROVE_SUCCESS", "사진 공개 사본을 승인했습니다."),
        PUBLISH_SUCCESS("REPORT_PUBLICATION_PUBLISH_SUCCESS", "리포트를 공개했습니다."),
        GET_SUCCESS("REPORT_PUBLICATION_GET_SUCCESS", "공개 리포트를 조회했습니다.");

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
