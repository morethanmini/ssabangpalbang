package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 실거래 원문 보완 재수집 요청(S15P31F104-207). 지정 구·기간만 실거래 Job을 실행한다. */
public record TransactionRecollectRequest(
        @Schema(description = "시군구 코드 5자리 1~25개(batch.ingest.lawd-codes에 있는 값만)", example = "[\"11680\"]")
        @NotEmpty(message = "재수집할 시군구 코드를 입력해 주세요.")
        @Size(max = 25, message = "시군구 코드는 25개 이하로 입력해 주세요.")
        List<@NotBlank(message = "시군구 코드를 입력해 주세요.")
                @Pattern(regexp = "[0-9]{5}", message = "시군구 코드는 숫자 5자리여야 합니다.") String> lawdCodes,

        @Schema(description = "시작 계약년월 yyyyMM", example = "202107")
        @NotBlank(message = "fromYm을 입력해 주세요.")
        @Pattern(regexp = "[0-9]{4}(0[1-9]|1[0-2])", message = "fromYm은 yyyyMM 형식이어야 합니다.")
        String fromYm,

        @Schema(description = "끝 계약년월 yyyyMM(포함)", example = "202112")
        @NotBlank(message = "toYm을 입력해 주세요.")
        @Pattern(regexp = "[0-9]{4}(0[1-9]|1[0-2])", message = "toYm은 yyyyMM 형식이어야 합니다.")
        String toYm
) {
}
