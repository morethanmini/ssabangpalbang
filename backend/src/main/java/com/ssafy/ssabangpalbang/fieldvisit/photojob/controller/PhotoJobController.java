package com.ssafy.ssabangpalbang.fieldvisit.photojob.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.dto.request.PhotoQualityDecisionRequest;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.dto.response.PhotoJobStatusResponse;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.response.PhotoJobResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/studies/{studyId}/field-visit/records/{recordId}/photo-job")
@Tag(name = "현장 사진 처리", description = "사진 기록의 품질 점검 작업 상태와 재시도·취소·재촬영 선택")
@SecurityRequirement(name = "bearerAuth")
public class PhotoJobController {

    private final PhotoJobService photoJobService;

    @GetMapping
    @Operation(
            summary = "사진 처리 상태 조회",
            description = "품질 점검 결과(quality)는 처리가 끝난 뒤에만 채워진다. "
                    + "status=REVIEW_REQUIRED이면 재촬영 또는 그대로 사용 선택이 필요하다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "미인증"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "권한 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "기록 또는 작업 없음")
    })
    public ResponseEntity<ApiResponse<PhotoJobStatusResponse>> get(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive(message = "기록 ID는 1 이상이어야 합니다.") Long recordId,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        PhotoJobStatusResponse body = photoJobService.get(
                studyId,
                authenticatedMember.memberId(),
                recordId
        );
        return ResponseEntity.ok(ApiResponse.success(
                PhotoJobResponseCode.FIELD_PHOTO_JOB_STATUS_SUCCESS,
                body
        ));
    }

    @PostMapping("/retry")
    @Operation(
            summary = "사진 처리 재시도",
            description = "재시도 가능한 실패 작업만 다시 처리한다. 진행 중이면 현재 상태를 그대로 돌려준다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "재시도 접수 또는 이미 진행 중"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "미인증"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "기록 또는 작업 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "재시도 불가 상태 또는 횟수 초과"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "사진 처리 기능 꺼짐")
    })
    public ResponseEntity<ApiResponse<PhotoJobStatusResponse>> retry(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive(message = "기록 ID는 1 이상이어야 합니다.") Long recordId,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        return toResponse(photoJobService.retry(
                studyId,
                authenticatedMember.memberId(),
                recordId
        ));
    }

    @PostMapping("/cancel")
    @Operation(
            summary = "사진 처리 취소",
            description = "대기·처리 중·검토 필요 작업을 취소한다. 이미 취소된 작업은 멱등 200."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "취소 또는 이미 취소됨"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "미인증"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "기록 또는 작업 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "이미 끝난 작업")
    })
    public ResponseEntity<ApiResponse<PhotoJobStatusResponse>> cancel(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive(message = "기록 ID는 1 이상이어야 합니다.") Long recordId,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        return toResponse(photoJobService.cancel(
                studyId,
                authenticatedMember.memberId(),
                recordId
        ));
    }

    @PutMapping("/quality-decision")
    @Operation(
            summary = "재촬영 권장 사진 선택 저장",
            description = "USE_AS_IS는 그대로 사용(캡션은 확정 표현 없이 생성), "
                    + "RETAKE는 이 작업을 끝내고 새로 촬영한다. 같은 선택 재요청은 멱등 200."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "선택 저장 또는 이미 저장됨"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "decision 값 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "미인증"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "기록 또는 작업 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "검토가 필요한 상태가 아님")
    })
    public ResponseEntity<ApiResponse<PhotoJobStatusResponse>> decide(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive(message = "기록 ID는 1 이상이어야 합니다.") Long recordId,
            @Valid @RequestBody PhotoQualityDecisionRequest request,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        return toResponse(photoJobService.decide(
                studyId,
                authenticatedMember.memberId(),
                recordId,
                request.decision()
        ));
    }

    private ResponseEntity<ApiResponse<PhotoJobStatusResponse>> toResponse(
            PhotoJobService.Result result
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                result.responseCode(),
                result.response()
        ));
    }
}
