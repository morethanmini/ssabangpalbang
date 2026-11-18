package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftObservation;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka.PhotoJobResultMessage;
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
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * BE-076 GPU 워커 전용 관찰(AI-004) 작업 창구. GPU 서버는 EC2에서 들어오는 연결과 Kafka를 쓸 수 없어 폴링한다.
 * 같은 GPU 워커가 쓰므로 {@code /internal/v1/deidentification/**}의 보안 체인·토큰을 함께 쓴다.
 */
@Hidden
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/deidentification/observation-tasks")
public class PhotoObservationTaskController {

    private final PhotoObservationTaskService taskService;
    private final DeidentificationProperties properties;

    /** 맡을 작업이 없으면 204를 돌려준다. */
    @PostMapping("/claim")
    public ResponseEntity<ApiResponse<PhotoObservationTaskService.Claim>> claim(
            @Valid @RequestBody ClaimRequest request
    ) {
        requireEnabled();
        return taskService.claim()
                .map(task -> ResponseEntity.ok(ApiResponse.success(
                        DeidentificationResponseCode.OBSERVATION_TASK_CLAIMED, task
                )))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{jobId}/complete")
    public ApiResponse<Void> complete(@PathVariable String jobId, @Valid @RequestBody CompleteRequest request) {
        requireEnabled();
        taskService.complete(jobId, request.attemptNo(), new PhotoJobResultMessage.Observation(
                request.state(),
                request.observations().stream()
                        .map(item -> new PhotoJobResultMessage.ObservationItem(item.observationId(), item.text()))
                        .toList(),
                new PhotoJobResultMessage.Meta(request.model(), request.promptVersion())
        ));
        return ApiResponse.success(DeidentificationResponseCode.OBSERVATION_TASK_COMPLETED);
    }

    @PostMapping("/{jobId}/fail")
    public ApiResponse<Void> fail(@PathVariable String jobId, @Valid @RequestBody FailRequest request) {
        requireEnabled();
        taskService.fail(jobId, request.attemptNo(), request.failCode(), request.failReason(), request.retryable());
        return ApiResponse.success(DeidentificationResponseCode.OBSERVATION_TASK_FAILED);
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.DEID_INTERNAL_ACCESS_DENIED);
        }
    }

    public record ClaimRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,100}") String workerId) {
    }

    public record Observation(
            @NotBlank @Size(max = FieldPhotoDraftObservation.MAX_ID_LENGTH) String observationId,
            @NotBlank @Size(max = FieldPhotoDraftObservation.MAX_TEXT_LENGTH) String text
    ) {
    }

    public record CompleteRequest(
            @NotNull @Min(1) Integer attemptNo,
            @NotNull PhotoJobResultMessage.AnalysisState state,
            @NotNull @Size(max = 20) List<@NotNull @Valid Observation> observations,
            @NotBlank @Size(max = PhotoJob.MAX_META_LENGTH) String model,
            @NotBlank @Size(max = PhotoJob.MAX_META_LENGTH) String promptVersion
    ) {
    }

    public record FailRequest(
            @NotNull @Min(1) @Max(Integer.MAX_VALUE) Integer attemptNo,
            @NotBlank @Size(max = PhotoJob.MAX_FAIL_CODE_LENGTH) String failCode,
            @NotBlank @Size(max = PhotoJob.MAX_FAIL_REASON_LENGTH) String failReason,
            @NotNull Boolean retryable
    ) {
    }
}
