package com.ssafy.ssabangpalbang.media.deidentification.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.ssabangpalbang.media.deidentification.DeidReleaseCodec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * GPU 비식별화 처리기 ↔ 백엔드 내부 API 계약(schema v1)이다.
 */
public final class DeidentificationDtos {

    private static final String WORKER_ID = "^[A-Za-z0-9._-]{1,100}$";
    private static final String CODE = "^[A-Z][A-Z0-9_]{0,49}$";

    private DeidentificationDtos() {
    }

    public record ClaimRequest(
            @NotBlank @Pattern(regexp = WORKER_ID) String workerId
    ) {
    }

    /** 맡은 작업. 원본 사진은 downloadUrl로 짧은 시간 동안만 받을 수 있다. */
    public record ClaimResponse(
            Long taskId,
            String leaseToken,
            Instant leaseExpiresAt,
            int attempt,
            Long sourceFileId,
            String contentType,
            Long sizeBytes,
            String downloadUrl,
            Instant downloadUrlExpiresAt,
            @Schema(description = "가리기 취소 작업이면 풀어 달라는 상자 목록(원본 픽셀). 일반 작업이면 null")
            List<DeidReleaseCodec.ReleaseBox> release
    ) {
    }

    public record UploadRequest(
            @NotBlank String leaseToken,
            @NotBlank String contentType,
            @Positive long sizeBytes
    ) {
    }

    /** 가린 사본을 올릴 주소. 처리기는 method/headers 그대로 업로드한다. */
    public record UploadResponse(
            Long uploadFileId,
            String uploadUrl,
            String method,
            Map<String, String> requiredHeaders,
            Instant uploadUrlExpiresAt
    ) {
    }

    /** detector·releasable·releaseCheck는 "가리기 취소" 판단용(선택, 예전 워커는 안 보냄). 없으면 저장하지 않는다. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Detection(
            @NotNull @Size(min = 4, max = 4) List<@NotNull @PositiveOrZero Integer> box,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double score,
            @Pattern(regexp = "^(egoblur|yunet|both)$") String detector,
            Boolean releasable,
            @Pattern(regexp = "^(none|recheck)$") String releaseCheck
    ) {
    }

    public record CompleteRequest(
            @NotBlank String leaseToken,
            @NotNull @Positive Long uploadFileId,
            @NotNull Boolean reviewRequired,
            @NotBlank @Size(max = 50) String pipelineVersion,
            @NotNull @Size(max = 200) List<@Valid @NotNull Detection> faces,
            @NotNull @Size(max = 200) List<@Valid @NotNull Detection> plates,
            @Size(max = 20) List<@NotNull @Pattern(regexp = CODE) String> reviewReasons,
            @Size(max = 40) List<@Valid @NotNull ReleaseResult> releaseResults
    ) {
    }

    /** 가리기 취소 작업에서 claim의 release 상자마다 돌려주는 결과. released=false면 그 상자는 계속 가렸다. */
    public record ReleaseResult(
            @NotNull @Pattern(regexp = "^(FACE|PLATE)$") String kind,
            @NotNull @Size(min = 4, max = 4) List<@NotNull @PositiveOrZero Integer> box,
            @NotNull Boolean released,
            @Pattern(regexp = CODE) String reason
    ) {
    }

    public record FailRequest(
            @NotBlank String leaseToken,
            @NotBlank @Pattern(regexp = CODE) String failCode,
            @NotNull Boolean retryable
    ) {
    }

    /** 처리 후 작업 상태. 처리기는 이 값으로 다음 행동을 정하지 않아도 된다. */
    public record TaskStatusResponse(
            Long taskId,
            String status,
            Long derivativeFileId,
            int attempt
    ) {
    }
}
