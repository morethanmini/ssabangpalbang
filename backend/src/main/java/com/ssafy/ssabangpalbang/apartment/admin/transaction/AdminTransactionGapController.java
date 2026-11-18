package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeRefreshRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.TransactionRecollectRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.AdminTransactionResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionRecollectResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 미매칭 실거래 조회·원문 조회·원문 보완 재수집 API(S15P31F104-207, ADMIN-BE-002)와 묶음 거리 추천
 * (spec-geo-candidate-recommend).
 * BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 실거래 결손",
        description = "매칭에 실패한 실거래(PENDING 결손)를 aptSeq별로 묶어 보고, 원문을 확인하고, 원문을 보완 재수집합니다. "
                + "BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class AdminTransactionGapController {

    private final AdminTransactionGapQueryService queryService;
    private final AdminTransactionRecollectService recollectService;
    private final GapRecommendationQueryService recommendationQueryService;
    private final AptSeqGeocodeService geocodeService;

    @GetMapping(AdminApartmentPaths.TRANSACTION_GAPS + "/groups")
    @Operation(
            summary = "미매칭 실거래 묶음 조회",
            description = "PENDING 실거래 결손을 payload aptSeq로 묶어 결손이 많은 순으로 반환합니다. aptSeq를 주면 그 묶음만 반환합니다. 묶음마다 단지명 표기, 법정동, 도로명·지번·"
                    + "건축연도(원문), 동·계약월·사유별 건수, 후보 아파트와 후보별 원문 비교 경고(candidateWarnings), 살아 있는 수동 규칙, "
                    + "이미 저장된 거래와 연결 아파트를 담습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "묶음 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "aptSeq·시군구·사유·페이지 값이 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<PageResponse<TransactionGapGroupItem>> getGroups(
            @Parameter(description = "payload aptSeq 정확 일치(20자 이하). 주면 그 묶음만(0 또는 1개) 반환", example = "11680-4220")
            @RequestParam(required = false) String aptSeq,
            @Parameter(description = "시군구 코드 5자리(payload sggCd)", example = "11680")
            @RequestParam(required = false) String districtCode,
            @Parameter(description = "사유 APARTMENT_NOT_FOUND, AMBIGUOUS_MATCH, REVIEW_REQUIRED, INVALID_FIELD, PARSE_ERROR", example = "APARTMENT_NOT_FOUND")
            @RequestParam(required = false) String reasonCode,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_TRANSACTION_GAP_GROUPS_SUCCESS,
                queryService.getGroups(aptSeq, districtCode, reasonCode, page, size)
        );
    }

    @GetMapping(AdminApartmentPaths.TRANSACTION_GAPS + "/groups/{aptSeq}/recommendations")
    @Operation(
            summary = "미매칭 묶음 거리 추천 조회",
            description = "aptSeq 묶음의 대표 주소(최빈 지번, 없으면 최빈 도로명)와 저장된 카카오 좌표로, 같은 법정동의 현재 단지를 거리순 최대 3개 "
                    + "근거(거리·거리 같음·준공연도 차·동 번호 일치·이 aptSeq 연결 수·매처 후보·지운 규칙)와 함께 반환합니다. 카카오를 부르지 않고 "
                    + "아무것도 바꾸지 않습니다. 좌표가 아직 없으면 status=NOT_GEOCODED입니다. 자동 연결은 하지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "추천 조회 성공(없는 aptSeq는 status=NO_ADDRESS)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "aptSeq가 비었거나 20자 초과(COMMON_INVALID_REQUEST, field=aptSeq)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음(COMMON_FORBIDDEN)")
    })
    public ApiResponse<GapRecommendationResponse> getRecommendations(
            @Parameter(description = "payload aptSeq(20자 이하)", example = "11350-120")
            @PathVariable String aptSeq
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_SUCCESS,
                recommendationQueryService.getRecommendations(aptSeq)
        );
    }

    @PostMapping(AdminApartmentPaths.TRANSACTION_GAPS + "/groups/{aptSeq}/recommendations/geocode")
    @Operation(
            summary = "미매칭 묶음 대표 주소 위치 계산",
            description = "대표 주소를 다시 계산하고, 캐시가 없거나 대표 주소가 바뀌었거나 force=true면 카카오 주소 검색(aptSeq당 최대 2회)으로 좌표를 "
                    + "구해 저장한 뒤 조회와 같은 형식으로 반환합니다(geocodeCalled). 매칭·결손·규칙은 바꾸지 않습니다. 본문 없음 = force false."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "계산 완료(결과 status는 GEOCODED·NOT_FOUND·NO_ADDRESS·SKIPPED_NO_APARTMENT)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "aptSeq 또는 force 값 오류(COMMON_INVALID_REQUEST, field=aptSeq|force)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "카카오 주소 검색 실패(APARTMENT_GEOCODING_UNAVAILABLE, data null). 캐시는 FAILED로 남음")
    })
    public ApiResponse<GapRecommendationResponse> geocodeRecommendations(
            @Parameter(description = "payload aptSeq(20자 이하)", example = "11350-120")
            @PathVariable String aptSeq,
            @RequestBody(required = false) JsonNode body
    ) {
        GeocodeRefreshRequest request = GeocodeRefreshRequest.from(body).orElseThrow(
                () -> AdminTransactionQueryParameters.invalid("force", "force는 true 또는 false여야 합니다.")
        );
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_GEOCODED,
                geocodeService.geocode(aptSeq, request)
        );
    }

    @GetMapping(AdminApartmentPaths.TRANSACTION_GAPS)
    @Operation(
            summary = "미매칭 실거래 목록 조회",
            description = "PENDING 실거래 결손을 최근순으로 반환합니다. payload(원문), 매처가 시도한 키, 후보 아파트와 후보별 원문 비교 경고"
                    + "(candidateWarnings), 원문 id를 담습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "목록 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "aptSeq·동·기간·사유·페이지 값이 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<PageResponse<TransactionGapItem>> getGaps(
            @Parameter(description = "aptSeq", example = "11680-4220") @RequestParam(required = false) String aptSeq,
            @Parameter(description = "동", example = "101") @RequestParam(required = false) String aptDong,
            @Parameter(description = "계약년월 시작 yyyyMM", example = "202107") @RequestParam(required = false) String fromYm,
            @Parameter(description = "계약년월 끝 yyyyMM", example = "202112") @RequestParam(required = false) String toYm,
            @Parameter(description = "사유", example = "AMBIGUOUS_MATCH") @RequestParam(required = false) String reasonCode,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_TRANSACTION_GAPS_SUCCESS,
                queryService.getGaps(aptSeq, aptDong, fromYm, toYm, reasonCode, page, size)
        );
    }

    @GetMapping(AdminApartmentPaths.TRANSACTION_SOURCES)
    @Operation(
            summary = "실거래 원문 조회",
            description = "dedupKey 또는 gapKey로 보관된 API 원문을 처음 관측순으로 반환합니다. 같은 거래로 합쳐진 정정·쌍둥이 원문이 여러 행일 수 있습니다. "
                    + "원문 보관 기능 배포 전에 저장된 거래는 sourceAvailable=false입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "원문 조회 성공(없으면 빈 목록)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "dedupKey·gapKey 중 하나만 보내지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<TransactionSourceResponse> getSources(
            @Parameter(description = "dedup_key", example = "11680-4220|2026-09-15|84.97|12|101")
            @RequestParam(required = false) String dedupKey,
            @Parameter(description = "결손 gap_key(dedup_key 또는 RAW: 키)") @RequestParam(required = false) String gapKey
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_TRANSACTION_SOURCES_SUCCESS,
                queryService.getSources(dedupKey, gapKey)
        );
    }

    @PostMapping(AdminApartmentPaths.TRANSACTIONS + "/recollect")
    @Operation(
            summary = "실거래 원문 보완 재수집",
            description = "지정한 구·계약월만 새 runKey로 실거래 적재 Job을 실행합니다(아파트 Job은 실행하지 않음). 비동기로 진행되며 바로 202를 "
                    + "반환합니다. 적재 Job이 실행 중이면 409입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202", description = "재수집 시작"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "구 코드·기간 오류 또는 수집 설정에 없는 구"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "적재 Job·다른 관리자 변경 실행 중(ADMIN_TRANSACTION_INGEST_RUNNING) 또는 runKey 소진·등록 거절(ADMIN_TRANSACTION_RECOLLECT_REJECTED)")
    })
    public ResponseEntity<ApiResponse<TransactionRecollectResponse>> recollect(
            @Valid @RequestBody TransactionRecollectRequest request
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_TRANSACTION_RECOLLECT_STARTED,
                recollectService.recollect(request)
        ));
    }
}
