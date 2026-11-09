package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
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

    @PutMapping("/api/v1/studies/{studyId}/field-visit/publication-photos/{fieldRecordId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리포트 생성 전 내 사진 공개 미리 승인",
            description = "사진 작성자 본인만. 최신 READY 사본만 승인할 수 있습니다(아니면 409). "
                    + "리포트가 생기면 공개 전 점검에서 이 사진은 승인된 상태로 보이고, 기록 공개 동의·스터디장 공개는 따로 필요합니다. "
                    + "다시 보내도 같습니다.")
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
    @Operation(summary = "리포트 생성 전 내 사진 공개 미리 승인 철회",
            description = "사진 작성자 본인만. 승인한 적이 없어도 성공합니다.")
    public ApiResponse<Void> revoke(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive Long fieldRecordId
    ) {
        service.revoke(member.memberId(), studyId, fieldRecordId);
        return ApiResponse.success(Code.REVOKE_SUCCESS);
    }

    private enum Code implements ResponseCode {
        LIST_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_LIST_SUCCESS", "내 사진 공개 여부를 조회했습니다."),
        APPROVE_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_APPROVE_SUCCESS", "사진 공개를 미리 승인했습니다."),
        REVOKE_SUCCESS("FIELD_VISIT_PHOTO_PREAPPROVAL_REVOKE_SUCCESS", "사진 공개 미리 승인을 철회했습니다.");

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
