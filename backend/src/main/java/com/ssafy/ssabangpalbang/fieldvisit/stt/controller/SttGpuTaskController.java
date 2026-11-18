package com.ssafy.ssabangpalbang.fieldvisit.stt.controller;

import com.ssafy.ssabangpalbang.fieldvisit.stt.service.SttGpuTaskService;
import com.ssafy.ssabangpalbang.fieldvisit.stt.service.SttTranscriptSegment;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.media.deidentification.DeidentificationResponseCode;
import com.ssafy.ssabangpalbang.media.deidentification.config.DeidentificationProperties;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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

import java.util.List;

/**
 * AI-015 GPU 워커 전용 녹음 변환 작업 창구. GPU 서버는 EC2에서 들어오는 연결과 Kafka를 쓸 수 없어 폴링한다.
 * 같은 GPU 워커가 쓰므로 {@code /internal/v1/deidentification/**}의 보안 체인·토큰을 함께 쓴다.
 * 계약: docs/contracts/ai-015-gpu-stt-worker.md
 */
@Hidden
@Validated
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.stt.gpu-worker",
        name = "enabled",
        havingValue = "true"
)
@RequestMapping("/internal/v1/deidentification/stt-tasks")
public class SttGpuTaskController {

    private final SttGpuTaskService taskService;
    private final DeidentificationProperties properties;

    /** 맡을 작업이 없으면 204를 돌려준다. */
    @PostMapping("/claim")
    public ResponseEntity<ApiResponse<SttGpuTaskService.Claim>> claim(@Valid @RequestBody ClaimRequest request) {
        requireEnabled();
        return taskService.claim(request.workerId())
                .map(task -> ResponseEntity.ok(ApiResponse.success(
                        DeidentificationResponseCode.STT_TASK_CLAIMED, task
                )))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{sttId}/complete")
    public ApiResponse<Void> complete(@PathVariable String sttId, @Valid @RequestBody CompleteRequest request) {
        requireEnabled();
        taskService.complete(
                sttId,
                request.attemptNo(),
                request.textContent(),
                request.segments() == null ? List.of() : request.segments().stream()
                        .map(segment -> new SttTranscriptSegment(
                                segment.startMs(), segment.endMs(), segment.text().strip()
                        ))
                        .toList(),
                request.model()
        );
        return ApiResponse.success(DeidentificationResponseCode.STT_TASK_COMPLETED);
    }

    @PostMapping("/{sttId}/fail")
    public ApiResponse<Void> fail(@PathVariable String sttId, @Valid @RequestBody FailRequest request) {
        requireEnabled();
        taskService.fail(sttId, request.attemptNo(), request.failCode(), request.failReason(), request.retryable());
        return ApiResponse.success(DeidentificationResponseCode.STT_TASK_FAILED);
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.DEID_INTERNAL_ACCESS_DENIED);
        }
    }

    public record ClaimRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,100}") String workerId) {
    }

    public record Segment(
            @NotNull @Min(0) Integer startMs,
            @NotNull @Min(0) Integer endMs,
            @NotBlank String text
    ) {
    }

    public record CompleteRequest(
            @NotNull @Min(1) Integer attemptNo,
            @NotBlank String textContent,
            @Size(max = 5000) List<@NotNull @Valid Segment> segments,
            @NotBlank @Size(max = 100) String model
    ) {
    }

    public record FailRequest(
            @NotNull @Min(1) @Max(Integer.MAX_VALUE) Integer attemptNo,
            @NotBlank @Size(max = 100) String failCode,
            @NotBlank @Size(max = 500) String failReason,
            @NotNull Boolean retryable
    ) {
    }
}
