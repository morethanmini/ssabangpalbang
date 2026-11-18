package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.fieldvisit.dto.FieldRecordResponseCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/studies/{studyId}/field-visit/photo-drafts")
@RequiredArgsConstructor
@Validated
@Tag(name = "현장 기록", description = "임장 현장 기록")
public class PhotoDraftController {

    private final PhotoDraftService photoDraftService;
    private final PhotoDraftApplyService photoDraftApplyService;

    @PostMapping
    @Operation(
            summary = "사진 초안 접수",
            description = "항목을 고르기 전 사진을 지금 임장의 본인 초안으로 받습니다. 같은 clientRequestId·같은 사진은 기존 초안을 200으로 돌려줍니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ApiResponse<PhotoDraftResponse>> create(
            @PathVariable @Positive Long studyId,
            @Valid @RequestBody PhotoDraftCreateRequest request,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        PhotoDraftService.CreateResult result = photoDraftService.create(
                studyId, authenticatedMember.memberId(), request
        );
        if (result.created()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(
                    ApiResponse.success(FieldRecordResponseCode.FIELD_PHOTO_DRAFT_CREATE_SUCCESS, result.body())
            );
        }
        return ResponseEntity.ok(
                ApiResponse.success(FieldRecordResponseCode.FIELD_PHOTO_DRAFT_ALREADY_CREATED, result.body())
        );
    }

    @GetMapping("/{draftId}")
    @Operation(summary = "사진 초안 조회", description = "본인 초안의 상태, AI 항목 추천, 적용 결과를 조회합니다.")
    @SecurityRequirement(name = "bearerAuth")
    public ApiResponse<PhotoDraftResponse> get(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive(message = "초안 ID는 1 이상이어야 합니다.") Long draftId,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        return ApiResponse.success(
                FieldRecordResponseCode.FIELD_PHOTO_DRAFT_DETAIL_SUCCESS,
                photoDraftService.get(studyId, authenticatedMember.memberId(), draftId)
        );
    }

    @PostMapping("/{draftId}/apply")
    @Operation(
            summary = "사진 초안 일괄 적용",
            description = "고른 항목마다 사진 연결(PHOTO)·관찰문(TEXT) 기록을 만들고, complete=true면 완료로 바꿉니다. "
                    + "하나라도 틀리면 아무것도 바꾸지 않습니다. 같은 applyRequestId·같은 내용 재전송은 처음 결과를 200으로 돌려줍니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ApiResponse<PhotoDraftApplyResponse>> apply(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive(message = "초안 ID는 1 이상이어야 합니다.") Long draftId,
            @Valid @RequestBody PhotoDraftApplyRequest request,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        PhotoDraftApplyService.ApplyResult result = photoDraftApplyService.apply(
                studyId, authenticatedMember.memberId(), draftId, request
        );
        if (result.replayed()) {
            return ResponseEntity.ok(
                    ApiResponse.success(FieldRecordResponseCode.FIELD_PHOTO_DRAFT_APPLY_REPLAYED, result.body())
            );
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(
                ApiResponse.success(FieldRecordResponseCode.FIELD_PHOTO_DRAFT_APPLY_SUCCESS, result.body())
        );
    }

    @DeleteMapping("/{draftId}")
    @Operation(summary = "사진 초안 취소", description = "적용 전 초안을 취소합니다. 이미 적용한 초안은 409입니다.")
    @SecurityRequirement(name = "bearerAuth")
    public ApiResponse<PhotoDraftResponse> cancel(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive(message = "초안 ID는 1 이상이어야 합니다.") Long draftId,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        return ApiResponse.success(
                FieldRecordResponseCode.FIELD_PHOTO_DRAFT_CANCEL_SUCCESS,
                photoDraftService.cancel(studyId, authenticatedMember.memberId(), draftId)
        );
    }
}
