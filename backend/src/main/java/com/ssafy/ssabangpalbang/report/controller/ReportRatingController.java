package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.report.dto.request.ReportRatingRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRankingResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRatingResponse;
import com.ssafy.ssabangpalbang.report.service.ReportRatingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** MENTOR-02 공개 리포트 별점과 TOP10 랭킹. */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "리포트 공개본 평가", description = "MENTOR-02 공개 리포트 별점, 전체·시도·시군구 TOP10")
public class ReportRatingController {

    private final ReportRatingService service;

    @GetMapping("/api/v1/report-publications/rankings")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개 리포트 TOP10",
            description = "로그인 회원 누구나. 살아 있는 공개본만, 평가 3건 이상만 넣고 평균 별점을 평가 수로 보정한 점수로 줄 세웁니다. "
                    + "cityCode(시도 2자리)·districtCode(시군구 5자리)를 비우면 전체입니다. "
                    + "기준을 넘는 리포트가 없으면 items가 비고 insufficient=true입니다. 광고·제휴는 섞지 않습니다.")
    public ApiResponse<ReportRankingResponse> ranking(
            @AuthenticationPrincipal AuthenticatedMember member,
            @RequestParam(required = false) @Pattern(regexp = "\\d{2}") String cityCode,
            @RequestParam(required = false) @Pattern(regexp = "\\d{5}") String districtCode
    ) {
        return ApiResponse.success(Code.RANKING_SUCCESS, service.ranking(member.memberId(), cityCode, districtCode));
    }

    @GetMapping("/api/v1/report-publications/{publicationId}/rating")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개 리포트 별점 요약",
            description = "로그인 회원 누구나. 평균·평가 수·내 별점·평가 가능 여부. 철회·숨김된 공개본은 404입니다.")
    public ApiResponse<ReportRatingResponse> get(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long publicationId
    ) {
        return ApiResponse.success(Code.GET_SUCCESS, service.get(member.memberId(), publicationId));
    }

    @PutMapping("/api/v1/report-publications/{publicationId}/rating")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개 리포트 별점 남기기",
            description = "그 스터디의 스터디장·스터디원·임장 참여자가 아닌 로그인 회원(아니면 403). 다시 보내면 덮어씁니다. "
                    + "평가는 리포트 기준이라 철회 뒤 다시 공개해도 남습니다.")
    public ApiResponse<ReportRatingResponse> rate(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long publicationId,
            @Valid @RequestBody ReportRatingRequest request
    ) {
        return ApiResponse.success(Code.RATE_SUCCESS, service.rate(member.memberId(), publicationId, request.score()));
    }

    @DeleteMapping("/api/v1/report-publications/{publicationId}/rating")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개 리포트 별점 지우기", description = "내 별점을 지웁니다. 없어도 성공합니다.")
    public ApiResponse<ReportRatingResponse> unrate(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long publicationId
    ) {
        return ApiResponse.success(Code.UNRATE_SUCCESS, service.unrate(member.memberId(), publicationId));
    }

    private enum Code implements ResponseCode {
        RANKING_SUCCESS("REPORT_RANKING_SUCCESS", "공개 리포트 랭킹을 조회했습니다."),
        GET_SUCCESS("REPORT_RATING_GET_SUCCESS", "별점 요약을 조회했습니다."),
        RATE_SUCCESS("REPORT_RATING_SAVE_SUCCESS", "별점을 남겼습니다."),
        UNRATE_SUCCESS("REPORT_RATING_DELETE_SUCCESS", "별점을 지웠습니다.");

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
