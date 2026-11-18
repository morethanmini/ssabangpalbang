package com.ssafy.ssabangpalbang.batch.web;

import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.PipelineResult;
import com.ssafy.ssabangpalbang.batch.run.PipelineTrigger;
import com.ssafy.ssabangpalbang.batch.run.RunResult;
import com.ssafy.ssabangpalbang.batch.run.RunStatus;
import com.ssafy.ssabangpalbang.batch.status.IngestStatusQueryService;
import com.ssafy.ssabangpalbang.batch.status.IngestStatusResponse;
import com.ssafy.ssabangpalbang.batch.web.dto.BatchPipelineRequest;
import com.ssafy.ssabangpalbang.batch.web.dto.BatchResponseCode;
import com.ssafy.ssabangpalbang.batch.web.dto.BatchRestartRequest;
import com.ssafy.ssabangpalbang.batch.web.dto.BatchRunResponse;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 적재 배치 내부 API(S15P31F104-163). {@code Authorization: Bearer {BATCH_INTERNAL_TOKEN}}만 허용한다
 * ({@code BatchInternalSecurityConfiguration}). nginx는 {@code /internal}을 외부로 프록시하지 않는다.
 * 실행 요청은 등록만 하고 바로 202로 응답한다. 결과는 {@code /status}와 원장으로 확인한다.
 */
@RestController
@RequestMapping("/internal/v1/batch")
@RequiredArgsConstructor
@Validated
@Tag(name = "내부 배치 적재", description = "아파트·실거래 적재 파이프라인 실행·재시작·수집 상태 조회. 내부 전용 API")
public class BatchInternalController {

    private final IngestJobRunner jobRunner;
    private final IngestStatusQueryService statusQueryService;

    @PostMapping("/pipelines")
    @Operation(
            summary = "적재 파이프라인 수동 실행",
            description = "새 runKey(yyyyMMdd_NNN)로 apartmentSyncJob → transactionSyncJob(fromYm~toYm)을 순서대로 실행합니다. "
                    + "아파트 Job 등록 후 바로 202를 반환하고, 나머지는 백그라운드에서 진행됩니다. "
                    + "적재 작업이 실행 중이면 409를 반환합니다. BATCH_INTERNAL_TOKEN만 허용합니다."
    )
    @SecurityRequirement(name = "batchInternalBearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "202", description = "파이프라인 시작(아파트 Job 등록)", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "기간 형식·범위 오류, 그날 runKey(999개) 소진, 서버 종료 중이라 파이프라인 실행기가 등록을 거절함"
                            + "(data.status=INVALID, 아무것도 실행하지 않음)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "내부 Token 누락·불일치 또는 Token 미설정",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "적재 작업 실행 중(data.status=ALREADY_RUNNING)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    })
    public ResponseEntity<ApiResponse<BatchRunResponse>> startPipeline(
            @Valid @RequestBody BatchPipelineRequest request
    ) {
        PipelineResult result = jobRunner.startPipeline(request.fromYm(), request.toYm(), PipelineTrigger.MANUAL);
        BatchRunResponse response = BatchRunResponse.of(result);
        if (result.status() != RunStatus.STARTED) {
            throw failure(result.status(), result.message(), response);
        }
        return accepted(BatchResponseCode.BATCH_PIPELINE_STARTED, response);
    }

    @PostMapping("/jobs/{jobName}/restart")
    @Operation(
            summary = "실패한 적재 Job 재시작",
            description = "같은 runKey의 실패한 실행을 같은 JobParameters로 재시작합니다(완료 Partition은 건너뜁니다). "
                    + "재시작을 등록하면 바로 202를 반환합니다. BATCH_INTERNAL_TOKEN만 허용합니다."
    )
    @SecurityRequirement(name = "batchInternalBearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "202", description = "재시작 등록", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "Job 이름·runKey·상태가 재시작할 수 없는 값(data.status=INVALID)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "내부 Token 누락·불일치 또는 Token 미설정",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "그 Job·runKey의 실행 기록 없음(data.status=NOT_FOUND)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "실행 중(ALREADY_RUNNING) 또는 이미 완료(ALREADY_COMPLETED)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    })
    public ResponseEntity<ApiResponse<BatchRunResponse>> restart(
            @Parameter(description = "apartmentSyncJob 또는 transactionSyncJob", example = "transactionSyncJob")
            @PathVariable String jobName,
            @Valid @RequestBody BatchRestartRequest request
    ) {
        RunResult result = jobRunner.restart(jobName, request.runKey());
        BatchRunResponse response = BatchRunResponse.of(jobName, request.runKey(), result);
        if (result.status() != RunStatus.STARTED) {
            throw failure(result.status(), result.message(), response);
        }
        return accepted(BatchResponseCode.BATCH_JOB_RESTARTED, response);
    }

    @GetMapping("/status")
    @Operation(
            summary = "적재 수집 상태 조회",
            description = "최신 거래일, 수집 범위, 지역·월별 마지막 성공 수집 시각, 최근 실행 결과, PENDING 결손 수를 조회합니다. "
                    + "BATCH_INTERNAL_TOKEN만 허용합니다."
    )
    @SecurityRequirement(name = "batchInternalBearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "조회 성공", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "lawdCode 형식 오류",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "내부 Token 누락·불일치 또는 Token 미설정",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    })
    public ResponseEntity<ApiResponse<IngestStatusResponse>> getStatus(
            @Parameter(description = "지역·월별 마지막 성공 시각을 거를 시군구 코드 5자리", example = "11680")
            @RequestParam(required = false)
            @Pattern(regexp = "\\d{5}", message = "시군구 코드는 숫자 5자리여야 합니다.")
            String lawdCode
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(BatchResponseCode.BATCH_STATUS_SUCCESS, statusQueryService.getStatus(lawdCode)));
    }

    private static ResponseEntity<ApiResponse<BatchRunResponse>> accepted(
            BatchResponseCode code,
            BatchRunResponse response
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(code, response));
    }

    private static BusinessException failure(RunStatus status, String message, BatchRunResponse response) {
        ErrorCode errorCode = switch (status) {
            case ALREADY_RUNNING -> ErrorCode.BATCH_JOB_ALREADY_RUNNING;
            case ALREADY_COMPLETED -> ErrorCode.BATCH_JOB_ALREADY_COMPLETED;
            case NOT_FOUND -> ErrorCode.BATCH_RUN_NOT_FOUND;
            case INVALID, STARTED -> ErrorCode.BATCH_RUN_INVALID;
        };
        return new BusinessException(errorCode, message, response.toErrorData());
    }
}
