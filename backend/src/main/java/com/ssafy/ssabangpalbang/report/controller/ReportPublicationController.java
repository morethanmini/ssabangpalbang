package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.report.dto.request.PhotosPublicRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPublicationPhotoApprovalRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPublicationTextOverrideRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationResponse;
import com.ssafy.ssabangpalbang.report.service.ReportPublicationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** BE-011·BE-012 리포트 공개본. 원본 리포트와 공개 버전 ID를 분리하고, 동의·사본 승인·텍스트 점검을 통과한 내용만 공개하며, 철회하면 바로 내린다. */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "리포트 공개본", description = "BE-011 동의·비식별 사본 승인·텍스트 점검을 통과한 공개본 생성·조회, BE-012 철회")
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
            description = "임장 참여자 본인만. 기록을 남긴 작성자 전원이 동의하면 그 자리에서 바로 공개됩니다"
                    + "(S15P31F104-289, 스터디장이 사진 공개를 켰으면 사진 포함). 문장 확인이 필요하면 공개하지 않고 "
                    + "스터디장이 publication으로 공개합니다. 다시 보내도 같습니다.")
    public ApiResponse<Void> consent(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId
    ) {
        service.consent(member.memberId(), reportId);
        try {
            service.publishIfAllConsented(reportId);
        } catch (BusinessException exception) {
            // 동의는 이미 저장됐다. 스터디장이 지금 공개할 수 없는 상태면 나중에 스터디장이 직접 공개한다.
        }
        return ApiResponse.success(Code.CONSENT_SUCCESS);
    }

    @PutMapping("/api/v1/reports/{reportId}/publication/photo-visibility")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "사진 공개 여부 정하기",
            description = "S15P31F104-289 스터디장만. 예면 공개할 때 가리기가 끝난 최신 사본을 모두 넣습니다. "
                    + "공개 중에 아니오로 바꾸면 사진이 든 공개본을 내립니다.")
    public ApiResponse<Void> setPhotosPublic(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @Valid @RequestBody PhotosPublicRequest request
    ) {
        service.setPhotosPublic(member.memberId(), reportId, request.photosPublic());
        return ApiResponse.success(Code.PHOTO_VISIBILITY_SUCCESS);
    }

    @PutMapping("/api/v1/reports/{reportId}/publication/photos/{fieldRecordId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "(사용 중단) 사진 한 장 비식별 사본 승인",
            description = "S15P31F104-289부터 사진 공개는 photo-visibility(예/아니오)로 정하고 이 승인은 공개 기준이 아닙니다. "
                    + "스터디장만 호출할 수 있고, 앱은 쓰지 않습니다.")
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

    @DeleteMapping("/api/v1/reports/{reportId}/publication")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개본 철회",
            description = "스터디장만. 살아 있는 공개본을 내립니다. 그 순간부터 조회(404)와 새 사진 URL 발급이 막히고, "
                    + "이미 발급된 사진 URL은 게이트웨이 만료 시각(expiresAt)까지 유효합니다. 공개본이 없어도 성공합니다. "
                    + "다시 공개하면 새 버전이 됩니다.")
    public ApiResponse<Void> withdraw(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId
    ) {
        service.withdraw(member.memberId(), reportId);
        return ApiResponse.success(Code.WITHDRAW_SUCCESS);
    }

    @DeleteMapping("/api/v1/reports/{reportId}/publication/consent")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 기록 공개 동의 철회",
            description = "임장 참여자 본인만. 공개 중이면 공개본이 함께 내려갑니다. 동의한 적이 없어도 성공합니다.")
    public ApiResponse<Void> revokeConsent(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId
    ) {
        service.revokeConsent(member.memberId(), reportId);
        return ApiResponse.success(Code.CONSENT_REVOKE_SUCCESS);
    }

    @DeleteMapping("/api/v1/reports/{reportId}/publication/photos/{fieldRecordId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "(사용 중단) 사진 한 장 사본 승인 철회",
            description = "S15P31F104-289부터 사진 공개는 photo-visibility로 정합니다. 스터디장만, 앱은 쓰지 않습니다.")
    public ApiResponse<Void> revokePhotoApproval(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @PathVariable @Positive Long fieldRecordId
    ) {
        service.revokePhotoApproval(member.memberId(), reportId, fieldRecordId);
        return ApiResponse.success(Code.PHOTO_REVOKE_SUCCESS);
    }

    @PutMapping("/api/v1/reports/{reportId}/publication/text-overrides")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개 전 위험 문장 가리기",
            description = "스터디장만. 공개 전 점검 textRisks에 있는 필드만 가능합니다(아니면 409 REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED). "
                    + "action은 HIDE만 받으며 공개본에서 고정 문구 [비공개 처리됨]으로 바뀝니다. 문장 고치기는 기록 작성자 재동의 정책 결정 후 지원합니다. "
                    + "원본 리포트·상세·자동 게시글·RAG는 바뀌지 않고 다음 공개 버전부터 반영됩니다. 같은 필드를 다시 보내면 덮어씁니다.")
    public ApiResponse<Void> saveTextOverride(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @Valid @RequestBody ReportPublicationTextOverrideRequest request
    ) {
        service.saveTextOverride(member.memberId(), reportId, request);
        return ApiResponse.success(Code.TEXT_OVERRIDE_SAVE_SUCCESS);
    }

    @DeleteMapping("/api/v1/reports/{reportId}/publication/text-overrides")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "문장 가리기 되돌리기",
            description = "스터디장만. 해당 필드의 가림을 지웁니다. 없어도 성공합니다. 살아 있는 공개본은 바뀌지 않습니다.")
    public ApiResponse<Void> deleteTextOverride(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId,
            @RequestParam @NotBlank @Size(max = 100) String fieldKey
    ) {
        service.deleteTextOverride(member.memberId(), reportId, fieldKey);
        return ApiResponse.success(Code.TEXT_OVERRIDE_DELETE_SUCCESS);
    }

    @GetMapping("/api/v1/report-publications/{publicationId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개본 조회",
            description = "로그인 회원 누구나. 공개 전용 필드만 있고 원본 메모·STT·원본 사진·작성자 계정은 없습니다. "
                    + "공개 뒤 사본이 내려가면 그 사진은 빠지고 excludedPhotos에 UNAVAILABLE로 셉니다.")
    public ResponseEntity<ApiResponse<ReportPublicationResponse>> get(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long publicationId
    ) {
        // 사본 서명 URL이 들어 있어 근거 원문 조회와 같이 캐시에 남기지 않는다.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(Code.GET_SUCCESS, service.get(member.memberId(), publicationId)));
    }

    private enum Code implements ResponseCode {
        PREVIEW_SUCCESS("REPORT_PUBLICATION_PREVIEW_SUCCESS", "공개 전 점검 결과를 조회했습니다."),
        CONSENT_SUCCESS("REPORT_PUBLICATION_CONSENT_SUCCESS", "공개에 동의했습니다."),
        PHOTO_APPROVE_SUCCESS("REPORT_PUBLICATION_PHOTO_APPROVE_SUCCESS", "사진 공개 사본을 승인했습니다."),
        PHOTO_VISIBILITY_SUCCESS("REPORT_PUBLICATION_PHOTO_VISIBILITY_SUCCESS", "사진 공개 여부를 정했습니다."),
        PUBLISH_SUCCESS("REPORT_PUBLICATION_PUBLISH_SUCCESS", "리포트를 공개했습니다."),
        GET_SUCCESS("REPORT_PUBLICATION_GET_SUCCESS", "공개 리포트를 조회했습니다."),
        WITHDRAW_SUCCESS("REPORT_PUBLICATION_WITHDRAW_SUCCESS", "공개본을 철회했습니다."),
        CONSENT_REVOKE_SUCCESS("REPORT_PUBLICATION_CONSENT_REVOKE_SUCCESS", "공개 동의를 철회했습니다."),
        PHOTO_REVOKE_SUCCESS("REPORT_PUBLICATION_PHOTO_REVOKE_SUCCESS", "사진 공개 사본 승인을 철회했습니다."),
        TEXT_OVERRIDE_SAVE_SUCCESS("REPORT_PUBLICATION_TEXT_OVERRIDE_SAVE_SUCCESS", "공개 문장을 가렸습니다."),
        TEXT_OVERRIDE_DELETE_SUCCESS("REPORT_PUBLICATION_TEXT_OVERRIDE_DELETE_SUCCESS", "공개 문장 가림을 되돌렸습니다.");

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
