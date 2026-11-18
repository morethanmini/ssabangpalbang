package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 수동 단지 등록 요청(S15P31F104-223). 좌표 범위·법정동 일치·중복 확인은 서비스가 검사한다.
 */
public record AdminApartmentCreateRequest(
        @Schema(description = "단지명", example = "개포주공6단지")
        @NotBlank(message = "단지명을 입력해 주세요.")
        @Size(max = 200, message = "단지명은 200자 이하로 입력해 주세요.")
        String name,

        @Schema(description = "도로명 또는 지번 주소", example = "서울특별시 강남구 개포로 311")
        @NotBlank(message = "도로명 또는 지번 주소를 입력해 주세요.")
        @Size(max = 300, message = "주소는 300자 이하로 입력해 주세요.")
        String address,

        @Schema(description = "법정동코드 10자리. 앞 5자리가 시군구 코드(districtCode)가 된다", example = "1168010300")
        @NotNull(message = "법정동코드를 입력해 주세요.")
        @Pattern(regexp = "^[0-9]{10}$", message = "법정동코드는 숫자 10자리여야 합니다.")
        String legalDongCode,

        @Schema(description = "시군구 이름", example = "강남구")
        @NotBlank(message = "시군구 이름을 입력해 주세요.")
        @Size(max = 50, message = "시군구 이름은 50자 이하로 입력해 주세요.")
        String districtName,

        @Schema(description = "법정동 이름", example = "개포동")
        @NotBlank(message = "법정동 이름을 입력해 주세요.")
        @Size(max = 50, message = "법정동 이름은 50자 이하로 입력해 주세요.")
        String dongName,

        @Schema(description = "위도(33.0~38.7)", example = "37.4812")
        @NotNull(message = "위도를 입력해 주세요.")
        Double latitude,

        @Schema(description = "경도(124.5~131.9)", example = "127.0654")
        @NotNull(message = "경도를 입력해 주세요.")
        Double longitude,

        @Schema(description = "세대수(1 이상). 모르면 생략(null)", example = "1960", nullable = true)
        @Min(value = 1, message = "세대수는 1 이상이어야 합니다.")
        Integer householdCount,

        @Schema(description = "준공 연월 yyyy-MM. 모르면 생략(null)", example = "1983-11", nullable = true)
        @Pattern(regexp = "^[0-9]{4}-(0[1-9]|1[0-2])$", message = "준공 연월은 yyyy-MM 형식이어야 합니다.")
        String completionYearMonth,

        @Schema(description = "주차 대수(0 이상). 모르면 생략(null)", example = "1500", nullable = true)
        @Min(value = 0, message = "주차 대수는 0 이상이어야 합니다.")
        Integer parkingSpaceCount,

        @Schema(description = "등록 근거·출처(1~500자)", example = "강남구청 공동주택 현황(2026-10) 확인. K-apt 미등재")
        @NotBlank(message = "등록 근거를 입력해 주세요.")
        @Size(max = 500, message = "등록 근거는 500자 이하로 입력해 주세요.")
        String sourceNote,

        @Schema(description = "중복 의심 후보를 확인하고 별개 단지로 등록하는지. 후보가 있으면 true여야 등록한다", nullable = true)
        Boolean confirmDistinct,

        @Schema(description = "확인한 후보 apartmentId 목록. 서버가 다시 찾은 후보를 모두 포함해야 한다", nullable = true)
        @Size(max = 50, message = "확인한 후보는 50개 이하로 보내 주세요.")
        List<Long> confirmedCandidateIds
) implements ManualApartmentInput {
}
