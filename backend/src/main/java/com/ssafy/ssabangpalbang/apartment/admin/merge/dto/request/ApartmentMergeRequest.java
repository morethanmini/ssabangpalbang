package com.ssafy.ssabangpalbang.apartment.admin.merge.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 아파트 병합(미리보기·실행) 요청(S15P31F104-238). 중복·대표 포함 여부는 서비스가 검사한다.
 */
public record ApartmentMergeRequest(
        @Schema(description = "대표 아파트 ID. id·단지코드가 그대로 남는다", example = "2107")
        @NotNull(message = "대표 아파트 ID를 입력해 주세요.")
        @Min(value = 1, message = "대표 아파트 ID는 1 이상이어야 합니다.")
        Long representativeId,

        @Schema(description = "흡수할 아파트 ID 1~5개. 병합 후 이 행들은 지워진다", example = "[2108]")
        @NotNull(message = "흡수할 아파트 ID를 입력해 주세요.")
        @Size(min = 1, max = 5, message = "흡수할 아파트는 1개 이상 5개 이하로 골라 주세요.")
        List<@NotNull(message = "흡수할 아파트 ID를 입력해 주세요.")
                @Min(value = 1, message = "흡수할 아파트 ID는 1 이상이어야 합니다.") Long> absorbedIds
) {
}
