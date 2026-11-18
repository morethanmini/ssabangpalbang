package com.ssafy.ssabangpalbang.locationledger.controller;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.security.PublicEndpointRateLimitFilter;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.locationledger.code.LocationLedgerResponseCode;
import com.ssafy.ssabangpalbang.locationledger.dto.response.AdminLocationUsageItem;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 지정 관리자의 회원 위치정보 이용 기록 열람(BE-032, Q6=A). {@code /api/v1/admin/review/**}라 REVIEW 권한은
 * 경로 규칙이 검사하고, 지정 관리자 목록은 서비스가 다시 검사한다. 허용·거부 모두 location_ledger_view_audit(V103)에 남는다.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/review/location-usage")
@Tag(name = "관리자 위치정보 이용 기록 열람", description = "BE-032(127). 관리자 세션 전용, 지정 관리자만 허용")
public class AdminLocationUsageController {

    private final LocationUsageQueryService service;

    @GetMapping
    @Operation(
            summary = "회원 위치정보 이용 기록 조회",
            description = "지정 관리자에게 한 회원의 원장을 최신순으로 준다. 열람과 지정 밖 관리자의 거부를 "
                    + "관리자 원장 열람 기록(location_ledger_view_audit)에 남긴다. 응답은 Cache-Control: no-store."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공(없는 회원은 빈 목록)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "memberId 없음·1 미만, page·size 범위 밖"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "403",
                    description = "REVIEW 권한 없음·CSRF(FORBIDDEN) 또는 지정 관리자 아님(LOCATION_LEDGER_VIEWER_REQUIRED)"
            )
    })
    public ResponseEntity<ApiResponse<PageResponse<AdminLocationUsageItem>>> getForMember(
            @AuthenticationPrincipal AdminPrincipal admin,
            @RequestParam Long memberId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request
    ) {
        PageResponse<AdminLocationUsageItem> response = service.getForAdmin(
                admin,
                PublicEndpointRateLimitFilter.clientIp(request),
                memberId,
                page,
                size
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(LocationLedgerResponseCode.ADMIN_LOCATION_USAGE_RETRIEVED, response));
    }
}
