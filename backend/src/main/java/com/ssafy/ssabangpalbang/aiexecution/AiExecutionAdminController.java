package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionAdminQueryService.Filter;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Detail;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.RunPage;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Summary;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 관리자 AI 실행 조회(ADMIN-002 B1). {@code /api/v1/admin/ai-ops/**}는 {@code ADMIN_AI_OPS} 권한이 필요하다
 * (AdminSecurityConfiguration의 경로 규칙). 읽기 전용이며 회원 식별자는 응답에 없다.
 */
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin/ai-ops/executions")
@Tag(name = "관리자 AI 실행 조회", description = "ADMIN-002 B1. AI_OPS 관리자 세션 전용 읽기 API입니다.")
public class AiExecutionAdminController {

    private final AiExecutionAdminQueryService service;

    @GetMapping
    @Operation(summary = "AI 실행 목록",
            description = "최신순(run ID 내림차순) 커서 페이지. 필터 값이 허용 목록에 없거나 from > to이면 400.")
    public ApiResponse<RunPage> list(
            @RequestParam(required = false) String featureType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String recordState,
            @RequestParam(required = false) String fallbackTier,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(
                AiExecutionResponseCode.AI_EXECUTION_LIST_SUCCESS,
                service.list(new Filter(featureType, status, recordState, fallbackTier, from, to), cursor, size));
    }

    @GetMapping("/summary")
    @Operation(summary = "AI 실행 요약",
            description = "기간·기능 필터의 건수·채택·재시도·지연·상위 원인·모델별 시도·토큰/비용. "
                    + "측정되지 않은 값은 null이며 측정 건수를 함께 돌려준다. 비교 기간·기준선은 제공하지 않는다.")
    public ApiResponse<Summary> summary(
            @RequestParam(required = false) String featureType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String recordState,
            @RequestParam(required = false) String fallbackTier,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to
    ) {
        return ApiResponse.success(
                AiExecutionResponseCode.AI_EXECUTION_SUMMARY_SUCCESS,
                service.summary(new Filter(featureType, status, recordState, fallbackTier, from, to)));
    }

    @GetMapping("/{runId}")
    @Operation(summary = "AI 실행 상세 타임라인",
            description = "실행·시도·이벤트. 없으면 404. 열린 지 오래된 실행은 recordState=INCOMPLETE이며 결과는 unknown이다.")
    public ApiResponse<Detail> get(@PathVariable @Positive Long runId) {
        return ApiResponse.success(AiExecutionResponseCode.AI_EXECUTION_GET_SUCCESS, service.get(runId));
    }
}
