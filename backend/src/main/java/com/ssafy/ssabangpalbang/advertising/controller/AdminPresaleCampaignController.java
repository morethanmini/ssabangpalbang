package com.ssafy.ssabangpalbang.advertising.controller;

import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.advertising.dto.response.*;
import com.ssafy.ssabangpalbang.advertising.response.CampaignResponseCode;
import com.ssafy.ssabangpalbang.advertising.service.PresaleCampaignService;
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
@RequestMapping("/api/v1/admin/bm/presale-campaigns")
@Tag(name="관리자 분양 캠페인",description="BE-071 관리자 BM 세션 전용. 내부 검수이며 실제 광고 게시 API가 아닙니다.")
public class AdminPresaleCampaignController {
    private final PresaleCampaignService service;
    @PostMapping
    @Operation(summary="분양·미분양 캠페인 초안 생성",description="최초 201, 동일 요청 UUID/본문 재시도 200. 외부 노출은 비활성입니다.")
    public ResponseEntity<ApiResponse<CampaignResponse>> create(@Valid @RequestBody CampaignCreateRequest request) {
        var result=service.create(request);
        return ResponseEntity.status(result.alreadyCreated()?HttpStatus.OK:HttpStatus.CREATED).body(ApiResponse.success(
                result.alreadyCreated()?CampaignResponseCode.CAMPAIGN_ALREADY_CREATED:CampaignResponseCode.CAMPAIGN_CREATED,result.response()));
    }
    @GetMapping
    @Operation(summary="관리자 캠페인 목록",description="논리 삭제 제외, id 내림차순. 업체 현재 상태를 반영한 내부 적격성 제공.")
    public ApiResponse<CampaignListResponse> list(@RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(CampaignResponseCode.CAMPAIGN_LIST_SUCCESS,service.list(page,size));
    }
    @GetMapping("/{campaignId}")
    @Operation(summary="관리자 캠페인 상세")
    public ApiResponse<CampaignResponse> get(@PathVariable @Positive Long campaignId) {
        return ApiResponse.success(CampaignResponseCode.CAMPAIGN_GET_SUCCESS,service.get(campaignId));
    }
    @GetMapping("/{campaignId}/audits")
    @Operation(summary="캠페인 변경·검수 이력",description="최신순. 삭제된 캠페인도 조회합니다.")
    public ApiResponse<CampaignAuditListResponse> audits(@PathVariable @Positive Long campaignId,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(CampaignResponseCode.CAMPAIGN_AUDIT_SUCCESS,service.audits(campaignId,page,size));
    }
    @PutMapping("/{campaignId}")
    @Operation(summary="소재 전체 교체",description="현재 version 필수. 새 revision 생성, 승인 해제 후 DRAFT. 업체 변경 불가.")
    public ApiResponse<CampaignResponse> update(@PathVariable @Positive Long campaignId,
            @Valid @RequestBody CampaignUpdateRequest request) {
        return ApiResponse.success(CampaignResponseCode.CAMPAIGN_UPDATED,service.update(campaignId,request));
    }
    @PatchMapping("/{campaignId}/status")
    @Operation(summary="검토 제출·보완·중지·만료",description="현재 version과 사유 필수. APPROVED 직접 전환은 거부합니다.")
    public ApiResponse<CampaignResponse> changeStatus(@PathVariable @Positive Long campaignId,
            @Valid @RequestBody CampaignStatusRequest request) {
        return ApiResponse.success(CampaignResponseCode.CAMPAIGN_STATUS_CHANGED,service.changeStatus(campaignId,request));
    }
    @PostMapping("/{campaignId}/reviews")
    @Operation(summary="현재 소재 검수 기록",description="version과 revision, 항목별 checks, 근거 참조와 사유 필요. APPROVE는 모든 확인 항목이 true여야 합니다.")
    public ApiResponse<CampaignResponse> review(@PathVariable @Positive Long campaignId,
            @Valid @RequestBody CampaignReviewRequest request) {
        return ApiResponse.success(CampaignResponseCode.CAMPAIGN_REVIEWED,service.review(campaignId,request));
    }
    @DeleteMapping("/{campaignId}")
    @Operation(summary="캠페인 논리 삭제",description="현재 version과 사유 필수. 소재·검수·감사 이력은 보존합니다.")
    public ApiResponse<Void> delete(@PathVariable @Positive Long campaignId,@Valid @RequestBody CampaignDeleteRequest request) {
        service.delete(campaignId,request);
        return ApiResponse.success(CampaignResponseCode.CAMPAIGN_DELETED);
    }
}
