package com.ssafy.ssabangpalbang.report.controller;

import org.springframework.web.bind.annotation.PostMapping;

import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoReviewResponse;

import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;

import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoReleaseRequest;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.report.dto.request.PhotosPublicRequest;
import com.ssafy.ssabangpalbang.report.dto.request.PublicationConsentRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPublicationPhotoApprovalRequest;
import com.ssafy.ssabangpalbang.report.dto.response.FieldVisitPhotoPreapprovalResponse;
import com.ssafy.ssabangpalbang.report.service.FieldVisitPhotoPreapprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 리포트 생성 전에 내 사진 공개 여부를 미리 정한다. 승인은 리포트 공개 전 점검에 그대로 이어진다. */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "리포트 공개본", description = "BE-011 동의·비식별 사본 승인·텍스트 점검을 통과한 공개본 생성·조회, BE-012 철회")
public class FieldVisitPhotoPreapprovalController {

    private final FieldVisitPhotoPreapprovalService service;

    @GetMapping("/api/v1/studies/{studyId}/field-visit/publication-photos")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리포트 생성 전 내 사진 공개 여부 조회",
            description = "진행 중인 임장의 참여자 본인만(개인 종료 후에도 세션이 진행 중이고 리포트가 없을 때). "
                    + "내가 찍은 사진의 최신 비식별 사본과 승인 여부를 돌려주며, READY일 때만 확인용 URL이 있습니다.")
    public ApiResponse<FieldVisitPhotoPreapprovalResponse> myPhotos(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId
    ) {
        return ApiResponse.success(Code.LIST_SUCCESS, service.myPhotos(member.memberId(), studyId));
    }

    @PutMapping("/api/v1/studies/{studyId}/field-visit/photo-publication")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리포트 생성 전 사진 공개 여부 정하기",
            description = "S15P31F104-289 스터디장만. 예/아니오 하나로 정하고, 예면 리포트를 공개할 때 가리기가 끝난 "
                    + "최신 사본을 모두 넣습니다. 진행 중인 임장에서만 됩니다.")
    public ApiResponse<Void> setPhotosPublic(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @Valid @RequestBody PhotosPublicRequest request
    ) {
        service.setPhotosPublic(member.memberId(), studyId, request.photosPublic());
        return ApiResponse.success(Code.VISIBILITY_SUCCESS);
    }

    @PutMapping("/api/v1/studies/{studyId}/field-visit/publication-consent")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리포트 생성 전 내 기록 공개 미리 동의",
            description = "S15P31F104-289 임장 참여자 본인(스터디원 포함). 리포트가 만들어지면 리포트 공개 동의로 옮겨지고, "
                    + "기록 작성자 전원이 동의했으면 바로 공개됩니다(사진 공개를 켰으면 사진 포함). 진행 중인 임장에서만 됩니다.")
    public ApiResponse<Void> setPublicationConsent(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @Valid @RequestBody PublicationConsentRequest request
    ) {
        service.setPublicationConsent(member.memberId(), studyId, request.consented());
        return ApiResponse.success(Code.CONSENT_SET_SUCCESS);
    }

    @PutMapping("/api/v1/studies/{studyId}/field-visit/publication-photos/{fieldRecordId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "(사용 중단) 리포트 생성 전 사진 한 장 미리 승인",
            description = "S15P31F104-289부터 사진 공개는 photo-publication(예/아니오)으로 정하고 이 승인은 공개 기준이 아닙니다. "
                    + "스터디장만 호출할 수 있고, 앱은 쓰지 않습니다.")
    public ApiResponse<Void> approve(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive Long fieldRecordId,
            @Valid @RequestBody ReportPublicationPhotoApprovalRequest request
    ) {
        service.approve(member.memberId(), studyId, fieldRecordId, request.derivativeId());
        return ApiResponse.success(Code.APPROVE_SUCCESS);
    }

    @DeleteMapping("/api/v1/studies/{studyId}/field-visit/publication-photos/{fieldRecordId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "(사용 중단) 리포트 생성 전 사진 한 장 미리 승인 철회",
            description = "S15P31F104-289부터 사진 공개는 photo-publication으로 정합니다. 스터디장만, 앱은 쓰지 않습니다.")
    public ApiResponse<Void> revoke(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive Long fieldRecordId
    ) {
        service.revoke(member.memberId(), studyId, fieldRecordId);
        return ApiResponse.success(Code.REVOKE_SUCCESS);
    }

    @GetMapping("/api/v1/studies/{studyId}/field-visit/publication-photos/{fieldRecordId}/review")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리포트 생성 전 내 사진 가린 곳 확인",
            description = "사진 작성자 본인만. 원본·최신 가린 사본 URL과 자동으로 가린 상자(detectedBoxes), "
                    + "가리기 취소 결과(release)를 돌려줍니다. 리포트 공개 화면의 review와 같은 모양입니다.")
    public ApiResponse<ReportPhotoReviewResponse> review(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive Long fieldRecordId
    ) {
        return ApiResponse.success(Code.REVIEW_SUCCESS, service.review(member.memberId(), studyId, fieldRecordId));
    }

    @PostMapping("/api/v1/studies/{studyId}/field-visit/publication-photos/{fieldRecordId}/releases")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리포트 생성 전 잘못 가린 부분 가리기 취소",
            description = "사진 작성자 본인만. detectedBoxes 중 releasable=true인 상자(kind·index)를 고르면 원본에서 다시 가리는 "
                    + "작업을 만들고, GPU가 그 상자만 가리지 않습니다(사람 얼굴·번호판으로 보이면 계속 가림). 이전 승인은 지우므로 새 사본을 "
                    + "다시 승인해야 합니다. 최신 사본이 아니면 409, 풀 수 없는 상자면 400입니다.")
    public ApiResponse<ReportPhotoRedactionResponse> release(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive Long fieldRecordId,
            @Valid @RequestBody ReportPhotoReleaseRequest request
    ) {
        return ApiResponse.success(
                Code.RELEASE_SUCCESS,
                service.release(member.memberId(), studyId, fieldRecordId, request)
        );
    }

    @PostMapping("/api/v1/studies/{studyId}/field-visit/publication-photos/{fieldRecordId}/confirm")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리포트 생성 전 가린 사본 확인(잘 가려졌어요)",
            description = "S15P31F104-289 스터디장만. 보고 있던 최신 사본(derivativeId)이 잘 가려졌다고 확인합니다. "
                    + "확인 필요(REVIEW_REQUIRED) 사본은 READY가 되어 사진 공개에 들어가고, READY면 그대로입니다. "
                    + "최신 사본이 아니면 409입니다.")
    public ApiResponse<ReportPhotoRedactionResponse> confirm(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive Long fieldRecordId,
            @Valid @RequestBody ReportPublicationPhotoApprovalRequest request
    ) {
        return ApiResponse.success(
                Code.CONFIRM_SUCCESS,
                service.confirm(member.memberId(), studyId, fieldRecordId, request.derivativeId())
        );
    }

    private enum Code implements ResponseCode {
        LIST_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_LIST_SUCCESS", "내 사진 공개 여부를 조회했습니다."),
        APPROVE_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_APPROVE_SUCCESS", "사진 공개를 미리 승인했습니다."),
        REVOKE_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_REVOKE_SUCCESS", "사진 공개 미리 승인을 철회했습니다."),
        REVIEW_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_REVIEW_SUCCESS", "사진 원본과 가린 사본을 조회했습니다."),
        RELEASE_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_RELEASE_REQUESTED", "가리기 취소를 요청했습니다."),
        CONFIRM_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_CONFIRM_SUCCESS", "가린 사본을 확인했습니다."),
        CONSENT_SET_SUCCESS("FIELD_VISIT_PUBLICATION_CONSENT_SET_SUCCESS", "내 기록 공개 동의를 정했습니다."),
        VISIBILITY_SUCCESS("FIELD_VISIT_PHOTO_PUBLICATION_SET_SUCCESS", "사진 공개 여부를 정했습니다.");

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
