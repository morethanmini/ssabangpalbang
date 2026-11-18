package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** 보류된 kaptCode를 수동 단지와 별개 단지로 확정하는 요청. 본문은 생략할 수 있다. */
public record KaptDistinctRequest(
        @Schema(description = "결정 메모(500자 이하)", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하로 입력해 주세요.")
        String note
) {
}
