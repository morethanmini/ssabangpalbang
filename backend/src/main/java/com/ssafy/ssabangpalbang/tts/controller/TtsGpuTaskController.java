package com.ssafy.ssabangpalbang.tts.controller;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.media.deidentification.DeidentificationResponseCode;
import com.ssafy.ssabangpalbang.media.deidentification.config.DeidentificationProperties;
import com.ssafy.ssabangpalbang.tts.service.TtsGpuTaskService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI-019 GPU 워커 전용 팔방이 음성 작업 창구. STT·가리기와 같은 GPU 워커가 쓰므로
 * {@code /internal/v1/deidentification/**}의 보안 체인·토큰을 함께 쓴다. 계약: docs/contracts/ai-019-gpu-tts-worker.md
 */
@Hidden
@Validated
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "ssabangpalbang.tts", name = "enabled", havingValue = "true")
@RequestMapping("/internal/v1/deidentification/tts-tasks")
public class TtsGpuTaskController {

    private final TtsGpuTaskService taskService;
    private final DeidentificationProperties properties;

    /** 맡을 작업이 없으면 204를 돌려준다. */
    @PostMapping("/claim")
    public ResponseEntity<ApiResponse<TtsGpuTaskService.Claim>> claim(@Valid @RequestBody ClaimRequest request) {
        requireEnabled();
        return taskService.claim(request.workerId())
                .map(task -> ResponseEntity.ok(ApiResponse.success(DeidentificationResponseCode.TTS_TASK_CLAIMED, task)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{taskId}/upload")
    public ApiResponse<TtsGpuTaskService.Upload> upload(
            @PathVariable @Positive Long taskId,
            @Valid @RequestBody UploadRequest request
    ) {
        requireEnabled();
        return ApiResponse.success(DeidentificationResponseCode.TTS_UPLOAD_ISSUED, taskService.issueUpload(
                taskId, request.leaseToken(), request.contentType(), request.sizeBytes()
        ));
    }

    @PostMapping("/{taskId}/complete")
    public ApiResponse<Void> complete(@PathVariable @Positive Long taskId, @Valid @RequestBody CompleteRequest request) {
        requireEnabled();
        taskService.complete(taskId, request.leaseToken(), request.uploadFileId(), request.model());
        return ApiResponse.success(DeidentificationResponseCode.TTS_TASK_COMPLETED);
    }

    @PostMapping("/{taskId}/fail")
    public ApiResponse<Void> fail(@PathVariable @Positive Long taskId, @Valid @RequestBody FailRequest request) {
        requireEnabled();
        taskService.fail(taskId, request.leaseToken(), request.failCode(), request.retryable());
        return ApiResponse.success(DeidentificationResponseCode.TTS_TASK_FAILED);
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.DEID_INTERNAL_ACCESS_DENIED);
        }
    }

    public record ClaimRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,100}") String workerId) {
    }

    public record UploadRequest(
            @NotBlank @Size(max = 64) String leaseToken,
            @NotBlank @Size(max = 100) String contentType,
            @Positive long sizeBytes
    ) {
    }

    public record CompleteRequest(
            @NotBlank @Size(max = 64) String leaseToken,
            @NotNull @Positive Long uploadFileId,
            @NotBlank @Size(max = 100) String model
    ) {
    }

    public record FailRequest(
            @NotBlank @Size(max = 64) String leaseToken,
            @NotBlank @Pattern(regexp = "[A-Z0-9_]{1,100}") String failCode,
            @NotNull Boolean retryable
    ) {
    }
}
