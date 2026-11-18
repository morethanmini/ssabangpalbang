package com.ssafy.ssabangpalbang.business.controller;

import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessStatusChangeRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDeleteRequest;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessAuditListResponse;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessLinksResponse;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessListResponse;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessResponse;
import com.ssafy.ssabangpalbang.business.response.BusinessResponseCode;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin/bm/businesses")
@Tag(name = "관리자 업체 관리", description = "BE-071 관리자 웹 세션 필수, 미연동 시 차단. 계약 업체 정보를 관리하며 광고는 자동 게시하지 않습니다.")
public class AdminBusinessController {
    private final AdminBusinessService service;

    @PostMapping
    @Operation(summary = "관리자 업체 등록", description = "관리자 권한 필수. 최초 201, 동일 요청 재시도 200, 내용 충돌 409.")
    public ResponseEntity<ApiResponse<BusinessResponse>> create(
            @Valid @RequestBody BusinessCreateRequest request) {
        var result = service.create(request);
        return ResponseEntity.status(result.alreadyCreated() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.success(result.alreadyCreated() ? BusinessResponseCode.BUSINESS_ALREADY_CREATED
                        : BusinessResponseCode.BUSINESS_CREATED, result.response()));
    }

    @GetMapping
    @Operation(summary = "관리자 업체 목록", description = "등록 관리자와 무관하게 모든 관리자가 조회합니다. 과거 신청 초안은 제외합니다. type을 여러 번 주면 그 유형만 돌려줍니다.")
    public ApiResponse<BusinessListResponse> list(
            @RequestParam(name = "type", required = false) List<BusinessType> types,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_LIST_SUCCESS, service.list(types, page, size));
    }

    @GetMapping("/{businessId}")
    @Operation(summary = "관리자 업체 상세 조회")
    public ApiResponse<BusinessResponse> get(@PathVariable @Positive Long businessId) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_GET_SUCCESS, service.get(businessId));
    }

    @GetMapping("/{businessId}/audits")
    @Operation(summary = "관리자 업체 변경 이력", description = "최신순. 삭제된 업체도 조회합니다.")
    public ApiResponse<BusinessAuditListResponse> audits(@PathVariable @Positive Long businessId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_AUDIT_SUCCESS, service.audits(businessId, page, size));
    }

    @GetMapping("/{businessId}/links")
    @Operation(summary = "업체에 연결된 콘텐츠 수", description = "삭제되지 않은 광고·제휴·중개사무소·매물 수. 상태 변경·삭제 전 영향 확인용입니다.")
    public ApiResponse<BusinessLinksResponse> links(@PathVariable @Positive Long businessId) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_LINKS_SUCCESS, service.links(businessId));
    }

    @PutMapping("/{businessId}")
    @Operation(summary = "관리자 업체 정보 수정", description = "details 전체 교체. 조회한 version 필수이며 오래된 버전은 409로 거부합니다.")
    public ApiResponse<BusinessResponse> update(
            @PathVariable @Positive Long businessId,
            @Valid @RequestBody BusinessUpdateRequest request) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_UPDATED, service.update(businessId, request));
    }

    @PatchMapping("/{businessId}/status")
    @Operation(summary = "업체 상태 변경·중지·만료", description = "현재 version과 변경 사유 필수. 재활성화는 재검토를 거칩니다.")
    public ApiResponse<BusinessResponse> changeStatus(@PathVariable @Positive Long businessId,
            @Valid @RequestBody BusinessStatusChangeRequest request) {
        return ApiResponse.success(BusinessResponseCode.BUSINESS_STATUS_CHANGED, service.changeStatus(businessId, request));
    }

    @DeleteMapping("/{businessId}")
    @Operation(summary = "업체 논리 삭제", description = "JSON 본문에 현재 version과 사유 필수. 연결 데이터·감사 이력은 보존합니다.")
    public ApiResponse<Void> delete(@PathVariable @Positive Long businessId,
            @Valid @RequestBody BusinessDeleteRequest request) {
        service.delete(businessId, request);
        return ApiResponse.success(BusinessResponseCode.BUSINESS_DELETED);
    }
}
