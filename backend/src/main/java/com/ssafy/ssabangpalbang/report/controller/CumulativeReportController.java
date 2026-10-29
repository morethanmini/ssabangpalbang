package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.report.dto.response.CumulativeReportResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportResponseCode;
import com.ssafy.ssabangpalbang.report.service.CumulativeReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Tag(name = "리포트", description = "AI 임장 리포트 조회 및 관리")
public class CumulativeReportController {

    private final CumulativeReportService cumulativeReportService;

    @GetMapping("/api/v1/apartments/{apartmentId}/reports/cumulative")
    @Operation(
            summary = "같은 단지 누적 리포트 조회",
            description = "같은 단지의 열람 가능한 최근 방문 리포트(최대 10개)를 방문일별로 모아 "
                    + "분야별 반복 의견·상충 의견·최근 변화를 규칙으로 정리합니다. "
                    + "원본 리포트는 바꾸지 않으며 외부 모델을 쓰지 않습니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "누적 리포트 조회 성공(리포트가 없으면 빈 목록)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "아파트 ID가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Access Token이 없거나 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 또는 회원을 찾을 수 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "서버 내부 오류")
    })
    public ApiResponse<CumulativeReportResponse> getCumulative(
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember,
            @Parameter(description = "아파트 ID", example = "1")
            @PathVariable Long apartmentId
    ) {
        return ApiResponse.success(
                ReportResponseCode.REPORT_CUMULATIVE_SUCCESS,
                cumulativeReportService.getCumulative(authenticatedMember.memberId(), apartmentId)
        );
    }
}
