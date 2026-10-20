package com.ssafy.ssabangpalbang.business.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessListResponse;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessResponse;
import com.ssafy.ssabangpalbang.business.response.BusinessResponseCode;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin/businesses")
@Tag(name = "관리자 업체 관리", description = "계약한 업체 정보를 운영자가 관리합니다. 업체 회원가입·신청·승인·광고 게시 기능이 아닙니다.")
@SecurityRequirement(name = "bearerAuth")
public class AdminBusinessController {
    private final AdminBusinessService service;

    @PostMapping
    @Operation(summary = "관리자 업체 등록", description = "관리자 권한 필수. 최초 201, 동일 요청 재시도 200, 내용 충돌 409.")
    public ResponseEntity<ApiResponse<BusinessResponse>> create(
            @AuthenticationPrincipal AuthenticatedMember member, @Valid @RequestBody BusinessCreateRequest request) {
        var result = service.create(member.memberId(), request);
        return ResponseEntity.status(result.alreadyCreated() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.success(result.alreadyCreated() ? BusinessResponseCode.BUSINESS_ALREADY_CREATED
                        : BusinessResponseCode.BUSINESS_CREATED, result.response()));
    }

    @GetMapping
    @Operation(summary = "관리자 업체 목록", description = "등록 관리자와 무관하게 모든 관리자가 조회합니다. 과거 신청 초안은 제외합니다.")
    public ApiResponse<BusinessListResponse> list(
            @AuthenticationPrincipal AuthenticatedMember member,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_LIST_SUCCESS, service.list(member.memberId(), page, size));
    }

    @GetMapping("/{businessId}")
    @Operation(summary = "관리자 업체 상세 조회")
    public ApiResponse<BusinessResponse> get(@AuthenticationPrincipal AuthenticatedMember member,
                                            @PathVariable @Positive Long businessId) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_GET_SUCCESS, service.get(member.memberId(), businessId));
    }

    @PutMapping("/{businessId}")
    @Operation(summary = "관리자 업체 정보 수정", description = "details 전체 교체. 조회한 version 필수이며 오래된 버전은 409로 거부합니다.")
    public ApiResponse<BusinessResponse> update(
            @AuthenticationPrincipal AuthenticatedMember member, @PathVariable @Positive Long businessId,
            @Valid @RequestBody BusinessUpdateRequest request) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_UPDATED, service.update(member.memberId(), businessId, request));
    }
}
