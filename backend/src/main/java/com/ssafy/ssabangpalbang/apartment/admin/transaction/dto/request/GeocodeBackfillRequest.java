package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** aptSeq 대표 주소 지오코딩 백필 요청(내부 배치 API). */
@Schema(description = "aptSeq 대표 주소 지오코딩 백필 요청")
public record GeocodeBackfillRequest(
        @NotNull(message = "target을 입력해 주세요.")
        @Pattern(regexp = "PENDING|LINKED", message = "target은 PENDING 또는 LINKED여야 합니다.")
        @Schema(description = "PENDING(미매칭 결손 aptSeq) 또는 LINKED(보정 표본: 저장 거래가 단지 1개에만 연결된 aptSeq)",
                example = "PENDING")
        String target,

        @Min(value = 1, message = "limit은 1 이상 1000 이하여야 합니다.")
        @Max(value = 1000, message = "limit은 1 이상 1000 이하여야 합니다.")
        @Schema(description = "이번에 처리할 최대 aptSeq 수(기본 200)", example = "500")
        Integer limit,

        @Schema(description = "true면 FAILED 캐시도 다시 시도(기본 false)", example = "false")
        Boolean retryFailed
) {

    public static final int DEFAULT_LIMIT = 200;

    public int limitOrDefault() {
        return limit == null ? DEFAULT_LIMIT : limit;
    }

    public boolean retryFailedOrDefault() {
        return Boolean.TRUE.equals(retryFailed);
    }
}
