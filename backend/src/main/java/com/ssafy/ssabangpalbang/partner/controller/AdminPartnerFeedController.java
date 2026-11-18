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
@RequestMapping("/api/v1/admin/bm/partners/preview")
public class AdminPartnerFeedController {
    private final PartnerFeedService service;
    @GetMapping @Operation(summary="승인 제휴 업체 내부 미리보기",description="실제 BM 관리자 세션 전용. 후보 적격성만 검증하며 앱 공개/상담 허가가 아닙니다. 빈 페이지도 커서를 확인합니다.")
    public ResponseEntity<ApiResponse<PartnerFeedResponse>> preview(@ModelAttribute PartnerFeedQuery query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(PartnerResponseCode.PARTNER_PREVIEW_SUCCESS,service.preview(query)));
    }
}
