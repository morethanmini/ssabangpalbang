package com.ssafy.ssabangpalbang.partner.controller;

import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.response.PartnerResponseCode;
import com.ssafy.ssabangpalbang.partner.service.PartnerProfileService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor @Validated
@RequestMapping("/api/v1/admin/bm/partners")
@Tag(name="관리자 이사·인테리어 제휴",description="BE-071 전용 BM 관리자 세션. 내부 검수이며 공개 추천/문의 전달/확정 견적 API가 아닙니다.")
public class AdminPartnerProfileController {
    private final PartnerProfileService service;
    @PostMapping @Operation(summary="계약 제휴 업체 프로필 초안 등록",description="최초201/동일 UUID와 본문 재시도200. 사업자당 한 프로필.")
    public ResponseEntity<ApiResponse<PartnerProfileResponse>> create(@Valid @RequestBody PartnerRequests.Create r) {
        var result=service.create(r);
        return ResponseEntity.status(result.alreadyCreated()?HttpStatus.OK:HttpStatus.CREATED).body(ApiResponse.success(
                result.alreadyCreated()?PartnerResponseCode.PARTNER_ALREADY_CREATED:PartnerResponseCode.PARTNER_CREATED,result.response()));
    }
    @GetMapping @Operation(summary="제휴 프로필 관리 목록",description="서울 업종/지역 필터. 구 필터에는 서울 전체 취급도 포함하며 regionCode=11은 서울 전체 목록입니다.")
    public ApiResponse<PartnerProfileResponse.Page<PartnerProfileResponse>> list(@RequestParam(required=false) BusinessType type,
            @RequestParam(required=false) String regionCode,@RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(PartnerResponseCode.PARTNER_LIST_SUCCESS,service.list(type,regionCode,page,size));
    }
    @GetMapping("/{partnerId}") @Operation(summary="제휴 프로필 관리 상세")
    public ApiResponse<PartnerProfileResponse> get(@PathVariable @Positive Long partnerId) {
        return ApiResponse.success(PartnerResponseCode.PARTNER_GET_SUCCESS,service.get(partnerId));
    }
    @PutMapping("/{partnerId}") @Operation(summary="제휴 소개·지역·사례·가격 안내 전체 교체",description="현재 version/사유 필요. 승인 해제 후 DRAFT, 같은 내용도 저장 이력이 남습니다.")
    public ApiResponse<PartnerProfileResponse> update(@PathVariable @Positive Long partnerId,@Valid @RequestBody PartnerRequests.Update r) {
        return ApiResponse.success(PartnerResponseCode.PARTNER_UPDATED,service.update(partnerId,r));
    }
    @PatchMapping("/{partnerId}/status") @Operation(summary="제휴 검토 제출·중지·만료",description="ACTIVE 직접 전환 불가. 검토 제출 시 현재 활성 사업자와 유효 계약 정보가 필요합니다.")
    public ApiResponse<PartnerProfileResponse> status(@PathVariable @Positive Long partnerId,@Valid @RequestBody PartnerRequests.Status r) {
        return ApiResponse.success(PartnerResponseCode.PARTNER_STATUS_CHANGED,service.changeStatus(partnerId,r));
    }
    @PostMapping("/{partnerId}/reviews") @Operation(summary="제휴 승인·보완·반려",description="두 현재 version·검수 근거·사유 필요. 승인 시 계약/사용권/연락처/가격 안내 checks 모두 true 필요.")
    public ApiResponse<PartnerProfileResponse> review(@PathVariable @Positive Long partnerId,@Valid @RequestBody PartnerRequests.Review r) {
        return ApiResponse.success(PartnerResponseCode.PARTNER_REVIEWED,service.review(partnerId,r));
    }
    @DeleteMapping("/{partnerId}") @Operation(summary="제휴 프로필 논리 삭제",description="현재 version과 사유 필요. 감사/검수 이력 보존, 복원 API 없음.")
    public ApiResponse<Void> delete(@PathVariable @Positive Long partnerId,@Valid @RequestBody PartnerRequests.Delete r) {
        service.delete(partnerId,r);return ApiResponse.success(PartnerResponseCode.PARTNER_DELETED);
    }
    @GetMapping("/{partnerId}/audits") @Operation(summary="제휴 변경·검수 이력",description="삭제 후에도 관리자에게 비공개 변경 이력을 제공합니다.")
    public ApiResponse<PartnerProfileResponse.Page<PartnerProfileResponse.Audit>> audits(@PathVariable @Positive Long partnerId,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(PartnerResponseCode.PARTNER_AUDIT_SUCCESS,service.audits(partnerId,page,size));
    }
}
