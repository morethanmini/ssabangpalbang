package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.moderation.dto.request.ContentReportCreateRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.ContentReportResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.ContentReportResponseCode;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/content-reports")
@RequiredArgsConstructor
@Validated
@Tag(name = "콘텐츠 신고", description = "게시글·댓글·채팅·스터디원 평가·AI 리포트·챗봇 답변 신고")
public class ContentReportController {

    private final ContentReportService contentReportService;

    @PostMapping
    @Operation(
            summary = "콘텐츠 신고 접수",
            description = "같은 대상을 다시 신고하면 새로 만들지 않고 기존 신고를 200으로 돌려줍니다"
                    + "(duplicate=true). 검토 전이면 사유·설명을 새 값으로 바꿉니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "201", description = "신고 접수"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "이미 접수된 신고"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "입력값 오류 또는 본인 콘텐츠 신고"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "신고할 수 없는 대상(없음·삭제·열람 권한 없음)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "429", description = "신고 횟수 초과")
    })
    public ResponseEntity<ApiResponse<ContentReportResponse>> create(
            @AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody ContentReportCreateRequest request
    ) {
        ContentReportResponse response = contentReportService.create(member.memberId(), request);
        if (response.duplicate()) {
            return ResponseEntity.ok(ApiResponse.success(
                    ContentReportResponseCode.CONTENT_REPORT_ALREADY_RECEIVED,
                    response
            ));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                ContentReportResponseCode.CONTENT_REPORT_CREATE_SUCCESS,
                response
        ));
    }

    @GetMapping("/{reportId}")
    @Operation(summary = "내 신고 조회", description = "본인이 낸 신고의 처리 상태만 조회합니다.")
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "없거나 다른 회원의 신고")
    })
    public ResponseEntity<ApiResponse<ContentReportResponse>> get(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long reportId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                ContentReportResponseCode.CONTENT_REPORT_GET_SUCCESS,
                contentReportService.get(member.memberId(), reportId)
        ));
    }
}
