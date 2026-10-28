package com.ssafy.ssabangpalbang.advertising.controller;

import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignFeedQuery;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignFeedResponse;
import com.ssafy.ssabangpalbang.advertising.response.CampaignResponseCode;
import com.ssafy.ssabangpalbang.advertising.service.CampaignFeedService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/advertising/presale-campaigns")
@Tag(name="분양 광고 조회",description="기존 앱 JWT 필수. 외부 노출 준비 전에는 빈 응답만 제공합니다.")
public class CampaignFeedController {
    private final CampaignFeedService service;

    @GetMapping
    @Operation(summary="앱 분양 광고 조회 계약",description="MAP/LIST 및 화면 bounds 필수. 현재 항상 DISABLED/빈 items이며 활성화 파라미터는 없습니다.")
    public ResponseEntity<ApiResponse<CampaignFeedResponse>> get(@Valid @ModelAttribute CampaignFeedQuery query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(CampaignResponseCode.CAMPAIGN_FEED_SUCCESS,service.disabled(query)));
    }

    @GetMapping("/{campaignId}")
    @Operation(summary="미공개 앱 분양 광고 상세",description="앱 JWT 필수. 공개 승인 전에는 모든 양의 ID에 동일한 404/no-store를 제공하며 관리자 자료를 조회하지 않습니다. Query parameter는 허용하지 않습니다.")
    public ResponseEntity<ApiResponse<Object>> detail(@PathVariable Long campaignId,
            @RequestParam MultiValueMap<String,String> parameters) {
        if(campaignId==null||campaignId<=0||!parameters.isEmpty())
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return ResponseEntity.status(ErrorCode.CAMPAIGN_NOT_FOUND.getStatus()).cacheControl(CacheControl.noStore())
                .body(ApiResponse.failure(ErrorCode.CAMPAIGN_NOT_FOUND));
    }
}
