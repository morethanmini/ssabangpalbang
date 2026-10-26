package com.ssafy.ssabangpalbang.apartment.admin.merge;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.request.ApartmentMergeRequest;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeCandidate;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeHistoryItem;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeResponse;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 관리자 분할 단지 병합 API(S15P31F104-238, ADMIN-BE-004).
 * BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 * 인증된 관리자({@link AdminPrincipal})의 관리자 계정 id를 병합자({@code merged_by})로 남긴다.
 */
@RestController
@RequestMapping(AdminApartmentPaths.APARTMENTS)
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 아파트 병합",
        description = "K-apt가 단지코드 여러 개로 나눠 등록한 단지를 대표 아파트 1개로 병합합니다. 미리보기·실행·이력·후보 추천. "
                + "BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class AdminApartmentMergeController {

    private final ApartmentMergeService mergeService;

    @PostMapping("/merge/preview")
    @Operation(
            summary = "아파트 병합 미리보기",
            description = "테이블별 이전 행 수, 충돌로 지울 찜·이미지 수, 병합 후 세대수·주차 합계, 경고를 계산합니다. 데이터를 바꾸지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "미리보기 계산 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "병합 대상·시군구·K-apt→수동·임대 단지 조건 위반"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음")
    })
    public ApiResponse<ApartmentMergePreviewResponse> preview(@Valid @RequestBody ApartmentMergeRequest request) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_MERGE_PREVIEW_SUCCESS,
                mergeService.preview(request)
        );
    }

    @PostMapping("/merge")
    @Operation(
            summary = "아파트 병합 실행",
            description = "한 트랜잭션에서 흡수 아파트를 참조하는 모든 행을 대표로 옮기고 흡수 아파트를 지웁니다. 흡수한 K-apt 단지코드는 "
                    + "별칭으로 남아 다음 동기화가 새 행을 만들지 않습니다. 되돌릴 수 없습니다. 적재 Job 실행 중이면 409입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "병합 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "병합 대상·시군구·K-apt→수동·임대 단지 조건 위반"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음(이미 병합된 흡수 대상 포함)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "아파트·실거래 적재 Job 실행 중")
    })
    public ApiResponse<ApartmentMergeResponse> merge(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody ApartmentMergeRequest request
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_MERGE_SUCCESS,
                mergeService.merge(request, admin.adminId())
        );
    }

    @GetMapping("/{apartmentId}/merge-history")
    @Operation(
            summary = "아파트 병합 이력 조회",
            description = "이 아파트가 대표였거나 흡수된 병합 이력을 최근순으로 반환합니다. 흡수돼 지금은 없는 아파트 ID로도 조회할 수 있습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "이력 조회 성공(없으면 빈 목록)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "아파트 ID가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<List<ApartmentMergeHistoryItem>> getHistory(
            @Parameter(description = "아파트 ID", example = "2107")
            @PathVariable @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.") Long apartmentId
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_MERGE_HISTORY_SUCCESS,
                mergeService.getHistory(apartmentId)
        );
    }

    @GetMapping("/merge-candidates")
    @Operation(
            summary = "아파트 병합 후보 조회",
            description = "저장된 실거래에서 같은 aptSeq가 같은 시군구 아파트 2개 이상에 연결된 경우를 후보로 반환합니다. "
                    + "이름에 '임대'가 들어간 아파트는 뺍니다. 자동 병합하지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "후보 조회 성공(없으면 빈 목록)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "시군구 코드가 숫자 5자리가 아님"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<List<ApartmentMergeCandidate>> getCandidates(
            @Parameter(description = "시군구 코드 5자리. 생략하면 전체", example = "11500")
            @RequestParam(required = false) String districtCode
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_MERGE_CANDIDATES_SUCCESS,
                mergeService.findCandidates(districtCode)
        );
    }
}
