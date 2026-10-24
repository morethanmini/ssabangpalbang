package com.ssafy.ssabangpalbang.advertising.controller;

import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignFeedQuery;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignFeedResponse;
import com.ssafy.ssabangpalbang.advertising.response.CampaignResponseCode;
import com.ssafy.ssabangpalbang.advertising.service.CampaignFeedService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/admin/bm/presale-campaigns/preview")
@Tag(name="관리자 광고 미리보기",description="BE-071 실제 BM 관리자 세션 전용. 운영 앱 피드나 게시 승인 API가 아닙니다.")
public class AdminCampaignFeedController {
    private final CampaignFeedService service;

    @GetMapping
    @Operation(summary="승인 광고 내부 미리보기",description="현재 승인 소재·업체·기간·서울 지역·viewport 검증. size는 DB 스캔 크기이며 빈 페이지에서도 nextCursor/hasMore를 확인합니다.")
    public ResponseEntity<ApiResponse<CampaignFeedResponse>> preview(@Valid @ModelAttribute CampaignFeedQuery query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(CampaignResponseCode.CAMPAIGN_PREVIEW_SUCCESS,service.preview(query)));
    }
}
