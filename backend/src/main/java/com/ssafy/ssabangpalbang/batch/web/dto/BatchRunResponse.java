package com.ssafy.ssabangpalbang.batch.web.dto;

import com.ssafy.ssabangpalbang.batch.run.PipelineResult;
import com.ssafy.ssabangpalbang.batch.run.RunResult;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 내부 배치 실행·재시작 결과.
 *
 * @param jobName        재시작이면 Job 이름, 파이프라인이면 null
 * @param runKey         파이프라인 {@code STARTED}면 새 runKey, 재시작이면 요청 runKey
 * @param status         {@code STARTED}, {@code ALREADY_RUNNING}, {@code ALREADY_COMPLETED}, {@code NOT_FOUND}, {@code INVALID}
 * @param jobExecutionId 등록한 실행(파이프라인은 아파트 Job), 실행 중인 실행, 또는 완료된 실행의 id
 * @param message        운영자용 설명
 */
@Schema(description = "내부 배치 실행·재시작 결과")
public record BatchRunResponse(
        @Schema(example = "transactionSyncJob", nullable = true) String jobName,
        @Schema(example = "20261022_001", nullable = true) String runKey,
        @Schema(example = "STARTED") String status,
        @Schema(example = "42", nullable = true) Long jobExecutionId,
        @Schema(example = "적재 파이프라인을 시작했습니다 · runKey=20261022_001") String message
) {

    public static BatchRunResponse of(PipelineResult result) {
        return new BatchRunResponse(null, result.runKey(), result.status().name(), result.jobExecutionId(),
                result.message());
    }

    public static BatchRunResponse of(String jobName, String runKey, RunResult result) {
        return new BatchRunResponse(jobName, runKey, result.status().name(), result.jobExecutionId(),
                result.message());
    }

    /** 오류 응답 {@code data}. null 항목은 넣지 않는다({@code BusinessException} 데이터는 null을 허용하지 않는다). */
    public Map<String, Object> toErrorData() {
        Map<String, Object> data = new LinkedHashMap<>();
        if (jobName != null) {
            data.put("jobName", jobName);
        }
        if (runKey != null) {
            data.put("runKey", runKey);
        }
        data.put("status", status);
        if (jobExecutionId != null) {
            data.put("jobExecutionId", jobExecutionId);
        }
        return data;
    }
}
