package com.ssafy.ssabangpalbang.locationledger.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.locationledger.code.LocationLedgerResponseCode;
import com.ssafy.ssabangpalbang.locationledger.dto.response.LocationUsageItem;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 본인 위치정보 이용 기록 열람. 다른 회원 ID를 받는 파라미터는 두지 않는다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/members/me/location-usage")
@Tag(name = "위치정보 이용 기록", description = "BE-032(127). 서버가 내 위치를 쓴 기록(좌표 없음)")
public class LocationUsageController {

    private final LocationUsageQueryService service;

    @GetMapping
    @Operation(
            summary = "내 위치정보 이용 기록 조회",
            description = "서버가 내 위치를 받아 처리한 기록을 최신순으로 준다. 좌표·거리는 기록하지 않는다. "
                    + "expiresAt은 현재 보존 기간 설정 기준 파기 예정 시각이다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "page < 0 또는 size가 1~50 밖"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Access Token 없음·오류")
    })
    public ResponseEntity<ApiResponse<PageResponse<LocationUsageItem>>> getMine(
            @AuthenticationPrincipal AuthenticatedMember member,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(
                        LocationLedgerResponseCode.LOCATION_USAGE_RETRIEVED,
                        service.getMine(member.memberId(), page, size)
                ));
    }
}
