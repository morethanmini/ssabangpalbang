package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.LinkReviewRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.LinkReviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.LinkTransactionItem;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.TransactionLinkItem;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 저장 실거래 연결 검수 API(S15P31F104-226, ADMIN-BE-003).
 * BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 * 인증된 관리자({@link AdminPrincipal})의 관리자 계정 id를 검수자({@code ADMIN:{id}})로 남긴다.
 */
@RestController
@RequestMapping(AdminApartmentPaths.TRANSACTION_LINKS)
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 실거래 연결 검수",
        description = "저장된 실거래가 올바른 아파트에 붙어 있는지 원문·아파트 정보와 대조하고 연결 단위 검수 상태를 남깁니다. "
                + "차이 경고는 확인 필요 표시이며 오매칭 확정이 아닙니다. BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class TransactionLinkController {

    private final TransactionReviewQueryService reviewQueryService;
    private final TransactionLinkReviewService linkReviewService;

    @GetMapping
    @Operation(
            summary = "연결 검수 목록 조회",
            description = "저장 거래를 (aptSeq, 동, 아파트) 연결로 묶어 원문 표본·아파트 정보·차이 경고·검수 상태를 반환합니다. "
                    + "부분일치·이름 일치 연결이 먼저 나옵니다. 확인 근거가 바뀐 CONFIRMED는 STALE로 보입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "목록 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "필터 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<PageResponse<TransactionLinkItem>> getLinks(
            @Parameter(description = "시군구 코드 5자리", example = "11680") @RequestParam(required = false) String districtCode,
            @Parameter(description = "aptSeq", example = "11680-4220") @RequestParam(required = false) String aptSeq,
            @Parameter(description = "아파트 ID(1 이상). 그 아파트에 붙은 연결만", example = "159")
            @RequestParam(required = false) Long apartmentId,
            @Parameter(description = "매칭 방식 MANUAL_RULE, ROAD_ADDRESS, NAME, NAME_PARTIAL", example = "NAME")
            @RequestParam(required = false) String matchMethod,
            @Parameter(description = "매처 버전", example = "match-v1") @RequestParam(required = false) String matcherVersion,
            @Parameter(description = "검수 상태 UNREVIEWED, CONFIRMED, ON_HOLD, STALE", example = "UNREVIEWED")
            @RequestParam(required = false) String reviewStatus,
            @Parameter(description = "차이 경고 ADDRESS_MISMATCH, BUILD_YEAR_GAP, MULTIPLE_ROAD_CANDIDATES", example = "ADDRESS_MISMATCH")
            @RequestParam(required = false) String warning,
            @Parameter(description = "true: 모든 거래에 원문 있음, false: 원문 없는 거래가 있음", example = "false")
            @RequestParam(required = false) Boolean sourceAvailable,
            @Parameter(description = "페이지(0부터)", example = "0") @RequestParam(required = false) Integer page,
            @Parameter(description = "페이지 크기(1~100)", example = "20") @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(
                RelinkResponseCode.ADMIN_TRANSACTION_LINKS_SUCCESS,
                reviewQueryService.getLinks(districtCode, aptSeq, apartmentId, matchMethod, matcherVersion, reviewStatus,
                        warning, sourceAvailable, page, size)
        );
    }

    @GetMapping("/{aptSeq}/transactions")
    @Operation(
            summary = "연결의 저장 거래 조회",
            description = "aptSeq(+동, +아파트)의 저장 거래를 최근 계약일순으로 원문(없으면 sourceAvailable=false)과 함께 반환합니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "파라미터 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<PageResponse<LinkTransactionItem>> getLinkTransactions(
            @Parameter(description = "aptSeq", example = "11680-4220") @PathVariable String aptSeq,
            @Parameter(description = "동. 비우면 모든 동", example = "101") @RequestParam(required = false) String aptDong,
            @Parameter(description = "아파트 ID. 비우면 모든 아파트", example = "3382") @RequestParam(required = false) Long apartmentId,
            @Parameter(description = "페이지(0부터)", example = "0") @RequestParam(required = false) Integer page,
            @Parameter(description = "페이지 크기(1~100)", example = "20") @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(
                RelinkResponseCode.ADMIN_TRANSACTION_LINK_TRANSACTIONS_SUCCESS,
                reviewQueryService.getLinkTransactions(aptSeq, aptDong, apartmentId, page, size)
        );
    }

    @PutMapping("/review")
    @Operation(
            summary = "연결 검수 상태 저장",
            description = "연결 (aptSeq, 동, 아파트)의 검수 상태(CONFIRMED·ON_HOLD·UNREVIEWED)와 메모를 저장하고, 확인 당시 근거(매처 버전·적용 규칙·"
                    + "원문 최대 id)를 함께 남깁니다. 거래는 바꾸지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "저장 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "상태·형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "그 연결의 저장 거래 없음")
    })
    public ApiResponse<LinkReviewResponse> review(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody LinkReviewRequest request
    ) {
        return ApiResponse.success(
                RelinkResponseCode.ADMIN_TRANSACTION_LINK_REVIEW_SUCCESS,
                linkReviewService.review(request, admin.adminId())
        );
    }
}
