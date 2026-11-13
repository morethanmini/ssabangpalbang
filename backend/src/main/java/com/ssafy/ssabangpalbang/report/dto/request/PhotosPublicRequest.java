package com.ssafy.ssabangpalbang.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** S15P31F104-289 스터디장이 정하는 사진 공개 여부. */
public record PhotosPublicRequest(
        @Schema(description = "true면 리포트를 공개할 때 가리기가 끝난 사진을 모두 함께 공개한다") @NotNull Boolean photosPublic
) {
}
