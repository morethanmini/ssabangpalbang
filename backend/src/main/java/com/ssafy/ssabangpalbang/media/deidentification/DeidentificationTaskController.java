package com.ssafy.ssabangpalbang.media.deidentification;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.media.deidentification.config.DeidentificationProperties;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.ClaimRequest;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.ClaimResponse;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.CompleteRequest;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.FailRequest;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.TaskStatusResponse;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.UploadRequest;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.UploadResponse;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GPU 비식별화 처리기(AI-002) 전용 내부 API. 사용자 API 문서에는 노출하지 않는다.
 */
@Hidden
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/deidentification/tasks")
public class DeidentificationTaskController {

    private final DeidentificationTaskService taskService;
    private final DeidentificationProperties properties;

    /** 맡을 작업이 없으면 204를 돌려준다. 처리기는 잠시 쉬었다가 다시 묻는다. */
    @PostMapping("/claim")
    public ResponseEntity<ApiResponse<ClaimResponse>> claim(
            @Valid @RequestBody ClaimRequest request
    ) {
        requireEnabled();
        return taskService.claim(request.workerId())
                .map(task -> ResponseEntity.ok(ApiResponse.success(
                        DeidentificationResponseCode.DEID_TASK_CLAIMED,
                        task
                )))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{taskId}/upload")
    public ResponseEntity<ApiResponse<UploadResponse>> upload(
            @PathVariable @Positive Long taskId,
            @Valid @RequestBody UploadRequest request
    ) {
        requireEnabled();
        return ResponseEntity.ok(ApiResponse.success(
                DeidentificationResponseCode.DEID_UPLOAD_ISSUED,
                taskService.issueUpload(taskId, request)
        ));
    }

    @PostMapping("/{taskId}/complete")
    public ResponseEntity<ApiResponse<TaskStatusResponse>> complete(
            @PathVariable @Positive Long taskId,
            @Valid @RequestBody CompleteRequest request
    ) {
        requireEnabled();
        return ResponseEntity.ok(ApiResponse.success(
                DeidentificationResponseCode.DEID_TASK_COMPLETED,
                taskService.complete(taskId, request)
        ));
    }

    @PostMapping("/{taskId}/fail")
    public ResponseEntity<ApiResponse<TaskStatusResponse>> fail(
            @PathVariable @Positive Long taskId,
            @Valid @RequestBody FailRequest request
    ) {
        requireEnabled();
        return ResponseEntity.ok(ApiResponse.success(
                DeidentificationResponseCode.DEID_TASK_FAILED,
                taskService.fail(taskId, request)
        ));
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.DEID_INTERNAL_ACCESS_DENIED);
        }
    }
}
