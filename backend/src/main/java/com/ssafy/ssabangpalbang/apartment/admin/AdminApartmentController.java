package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentSearchCondition;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentUpdateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentConvertRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentDuplicateCheckRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentGeocodeRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.KaptCodes;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.KaptDistinctRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentDetailResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentListItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentGeocodeResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptDuplicateItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptLinkDecisionResponse;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 관리자 아파트 기준정보 API(S15P31F104-223, ADMIN-BE-001).
 *
 * <p>BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 * 인증된 관리자({@link AdminPrincipal})의 관리자 계정 id를 등록·수정·결정자({@code created_by}·{@code updated_by}·
 * {@code decided_by})와 결손 해결자({@code ADMIN:{id}})로 남긴다.
 */
@RestController
@RequestMapping(AdminApartmentPaths.APARTMENTS)
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 아파트 기준정보",
        description = "아파트 수동 등록·수정, 중복 확인, 주소 검색, K-apt 중복 보류 전환·별개 확정. "
                + "BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class AdminApartmentController {

    private final AdminApartmentService adminApartmentService;

    @GetMapping
    @Operation(summary = "관리자 아파트 목록 조회", description = "단지명·주소·단지코드 검색어, 시군구, 출처(KAPT·MANUAL)로 거르고 최근 수정순으로 반환합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "목록 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "검색 조건 또는 페이지 값이 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<PageResponse<AdminApartmentListItem>> search(
            @Parameter(description = "단지명·주소·단지코드 검색어", example = "개포")
            @RequestParam(required = false) String keyword,
            @Parameter(description = "시군구 코드 5자리", example = "11680")
            @RequestParam(required = false) String districtCode,
            @Parameter(description = "출처 KAPT 또는 MANUAL", example = "MANUAL")
            @RequestParam(required = false) String source,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_LIST_SUCCESS,
                adminApartmentService.search(AdminApartmentSearchCondition.of(keyword, districtCode, source, page, size))
        );
    }

    @GetMapping("/kapt-duplicates")
    @Operation(
            summary = "K-apt 중복 의심 보류 목록 조회",
            description = "아파트 동기화가 수동 단지와 같아 보여 저장을 보류한 K-apt 단지(PENDING MANUAL_DUPLICATE_SUSPECTED 결손)를 최근 관측순으로 반환합니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "보류 목록 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<List<KaptDuplicateItem>> getKaptDuplicates() {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_KAPT_DUPLICATE_LIST_SUCCESS,
                adminApartmentService.getKaptDuplicates()
        );
    }

    @GetMapping("/{apartmentId}")
    @Operation(summary = "관리자 아파트 상세 조회", description = "출처·등록 근거·등록/수정자와 K-apt 연결 결정을 함께 반환합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "상세 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "아파트 ID가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음")
    })
    public ApiResponse<AdminApartmentDetailResponse> getDetail(
            @Parameter(description = "아파트 ID", example = "1")
            @PathVariable @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.") Long apartmentId
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_DETAIL_SUCCESS,
                adminApartmentService.getDetail(apartmentId)
        );
    }

    @PostMapping("/duplicate-check")
    @Operation(
            summary = "수동 등록 전 중복 확인",
            description = "같은 시군구에서 도로명 키·단지명 키로 기존 단지 후보와 K-apt 적재 실패 단지를 찾습니다. "
                    + "verdict는 NO_CANDIDATE, DUPLICATE_SUSPECTED, KAPT_LOAD_FAILED 중 하나입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "중복 확인 완료"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "필수값 누락·법정동코드 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<ApartmentDuplicateCheckResponse> checkDuplicate(
            @Valid @RequestBody ApartmentDuplicateCheckRequest request
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_DUPLICATE_CHECK_SUCCESS,
                adminApartmentService.checkDuplicate(request)
        );
    }

    @PostMapping("/geocode")
    @Operation(summary = "주소 좌표 검색", description = "카카오 주소 검색으로 도로명·지번 주소, 법정동코드, 좌표 후보를 최대 5건 반환합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "주소 검색 성공(결과 없으면 빈 목록)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "주소 누락"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "주소 검색 서비스 장애")
    })
    public ApiResponse<ApartmentGeocodeResponse> geocode(@Valid @RequestBody ApartmentGeocodeRequest request) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_GEOCODE_SUCCESS,
                adminApartmentService.geocode(request.address())
        );
    }

    @PostMapping
    @Operation(
            summary = "아파트 수동 등록",
            description = "K-apt에 없는 단지를 MANUAL-{UUID} 단지코드로 등록합니다. 서버가 중복 확인을 다시 하며, "
                    + "K-apt 적재 실패 단지면 거부하고, 중복 의심이면 confirmDistinct=true와 확인한 후보 id가 있어야 등록합니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "등록 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "필수값·형식·좌표 범위 오류, 주소 검색 법정동 불일치"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "중복 의심 후보 미확인 또는 K-apt 적재 실패 단지(data에 중복 확인 결과)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "주소 검색 서비스 장애")
    })
    public ResponseEntity<ApiResponse<AdminApartmentDetailResponse>> register(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody AdminApartmentCreateRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_CREATE_SUCCESS,
                adminApartmentService.register(request, admin.adminId())
        ));
    }

    @PatchMapping("/{apartmentId}")
    @Operation(
            summary = "수동 등록 아파트 수정",
            description = "MANUAL 단지의 수정 가능한 값 전체를 바꿉니다(생략한 선택값은 NULL). K-apt 단지는 수정할 수 없습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "수정 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "필수값·형식·좌표 범위 오류, 주소 검색 법정동 불일치"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "K-apt 단지(APARTMENT_SOURCE_READ_ONLY)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "주소 검색 서비스 장애")
    })
    public ApiResponse<AdminApartmentDetailResponse> update(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Parameter(description = "아파트 ID", example = "1")
            @PathVariable @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.") Long apartmentId,
            @Valid @RequestBody AdminApartmentUpdateRequest request
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_UPDATE_SUCCESS,
                adminApartmentService.update(apartmentId, request, admin.adminId())
        );
    }

    @PostMapping("/{manualApartmentId}/convert")
    @Operation(
            summary = "수동 단지를 K-apt 단지로 전환",
            description = "동기화가 보류한 kaptCode로 수동 단지의 단지코드를 바꾸고 출처를 KAPT로 바꿉니다. 아파트 ID와 참조는 그대로입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "전환 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "kaptCode 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트·보류 결손 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "수동 단지가 아님 또는 같은 kaptCode 아파트가 이미 있음")
    })
    public ApiResponse<AdminApartmentDetailResponse> convert(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Parameter(description = "수동 단지 아파트 ID", example = "3382")
            @PathVariable @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.") Long manualApartmentId,
            @Valid @RequestBody ApartmentConvertRequest request
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_CONVERT_SUCCESS,
                adminApartmentService.convert(manualApartmentId, request, admin.adminId())
        );
    }

    @PostMapping("/kapt-duplicates/{kaptCode}/distinct")
    @Operation(
            summary = "K-apt 단지를 별개 단지로 확정",
            description = "보류된 kaptCode를 수동 단지와 다른 단지로 확정합니다. 다음 아파트 동기화가 새 행으로 저장합니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "별개 확정 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "kaptCode 형식·메모 길이 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "보류 결손 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "같은 kaptCode 아파트가 이미 있음")
    })
    public ApiResponse<KaptLinkDecisionResponse> confirmDistinct(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Parameter(description = "보류된 K-apt 단지코드", example = "A10027136")
            @PathVariable @Pattern(regexp = KaptCodes.PATTERN, message = KaptCodes.MESSAGE) String kaptCode,
            @Valid @RequestBody(required = false) KaptDistinctRequest request
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_KAPT_DISTINCT_SUCCESS,
                adminApartmentService.confirmDistinct(kaptCode, request, admin.adminId())
        );
    }
}
