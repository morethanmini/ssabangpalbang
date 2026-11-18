package com.ssafy.ssabangpalbang.locationledger.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.locationledger.code.LocationLedgerResponseCode;
import com.ssafy.ssabangpalbang.locationledger.dto.request.LocationConsentAgreeRequest;
import com.ssafy.ssabangpalbang.locationledger.dto.response.LocationConsentResponse;
import com.ssafy.ssabangpalbang.locationledger.service.LocationConsentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/members/me/location-consent")
@Tag(name = "위치정보 동의", description = "BE-032(127). 위치정보 이용 동의·철회 이력. 화면은 FE 125 범위")
public class LocationConsentController {

    private final LocationConsentService service;

    @GetMapping
    @Operation(summary = "위치정보 이용 동의 상태 조회", description = "가장 최근 동의·철회 기준 상태. 이력이 없으면 NONE")
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Access Token 없음·오류")
    })
    public ResponseEntity<ApiResponse<LocationConsentResponse>> get(
            @AuthenticationPrincipal AuthenticatedMember member
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                LocationLedgerResponseCode.LOCATION_CONSENT_RETRIEVED,
                service.get(member.memberId())
        ));
    }

    @PutMapping
    @Operation(
            summary = "위치정보 이용 동의",
            description = "고지 버전에 동의한다. 최신 이력이 같은 버전의 동의면 새 이력 없이 같은 응답을 준다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "동의 기록 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "고지 버전 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Access Token 없음·오류")
    })
    public ResponseEntity<ApiResponse<LocationConsentResponse>> agree(
            @AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody LocationConsentAgreeRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                LocationLedgerResponseCode.LOCATION_CONSENT_AGREED,
                service.agree(member.memberId(), request.noticeVersion())
        ));
    }

    @DeleteMapping
    @Operation(
            summary = "위치정보 이용 동의 철회",
            description = "최신 이력이 동의일 때만 철회 이력을 남긴다. 그 밖에는 현재 상태를 그대로 돌려준다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "철회 처리 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Access Token 없음·오류")
    })
    public ResponseEntity<ApiResponse<LocationConsentResponse>> withdraw(
            @AuthenticationPrincipal AuthenticatedMember member
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                LocationLedgerResponseCode.LOCATION_CONSENT_WITHDRAWN,
                service.withdraw(member.memberId())
        ));
    }
}
