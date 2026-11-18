package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

@Schema(description = "사진 초안 접수 요청")
public record PhotoDraftCreateRequest(
        @NotBlank(message = "clientRequestId는 필수입니다.")
        @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$", message = "clientRequestId는 UUID 형식이어야 합니다.")
        @Schema(description = "접수 멱등 키. 같은 사진을 다시 보낼 때 그대로 쓴다", format = "uuid")
        String clientRequestId,

        @NotNull(message = "photoFileId는 필수입니다.")
        @Positive(message = "photoFileId는 1 이상이어야 합니다.")
        @Schema(description = "업로드를 마친 본인 FIELD_PHOTO 파일 ID", example = "901")
        Long photoFileId
) {
}
