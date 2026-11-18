package com.ssafy.ssabangpalbang.partner.controller;

import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.service.PartnerFeedService;
import com.ssafy.ssabangpalbang.partner.response.PartnerResponseCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/advertising/partners")
public class PartnerFeedController {
    private final PartnerFeedService service;
    @GetMapping @Operation(summary="단지 문맥의 제휴 조회 계약",description="앱 JWT 필수. 현재 항상 DISABLED/빈 items. 공개 활성화·문의 전달 기능 없음.")
    public ResponseEntity<ApiResponse<PartnerFeedResponse>> get(@ModelAttribute PartnerFeedQuery query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(PartnerResponseCode.PARTNER_FEED_SUCCESS,service.disabled(query)));
    }
}
