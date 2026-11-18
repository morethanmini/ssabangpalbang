package com.ssafy.ssabangpalbang.fieldvisit.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.fieldvisit.dto.request.ChecklistItemAddRequest;
import com.ssafy.ssabangpalbang.fieldvisit.dto.response.ChecklistItemAddResponse;
import com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistItemAddService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/studies/{studyId}/field-visit/checklist")
@Tag(name = "임장 체크리스트", description = "진행 중 임장 체크리스트에 항목 추가")
public class ChecklistItemController {

    private final ChecklistItemAddService checklistItemAddService;

    @PostMapping("/items")
    @Operation(summary = "전체 목록 항목을 내 체크리스트에 추가(같은 제목이 있으면 그 항목 반환)")
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "추가 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "이미 있는 항목 반환"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "요청 검증 실패"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "인증 실패"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "권한 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "체크리스트 또는 목록 항목 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "세션·참여자 종료 또는 리포트 잠금"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "항목 목록을 불러올 수 없음")
    })
    public ResponseEntity<ApiResponse<ChecklistItemAddResponse>> addItem(
            @PathVariable
            @Positive(message = "스터디 ID는 1 이상이어야 합니다.")
            Long studyId,
            @Valid @RequestBody ChecklistItemAddRequest request,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        ChecklistItemAddService.AddResult result = checklistItemAddService.add(
                studyId,
                authenticatedMember.memberId(),
                request.itemCode()
        );
        return ResponseEntity
                .status(result.httpStatus())
                .body(ApiResponse.success(result.responseCode(), result.body()));
    }
}
