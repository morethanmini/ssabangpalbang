package com.ssafy.ssabangpalbang.inquiry.controller;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.inquiry.dto.InquiryCapabilitiesResponse;
import com.ssafy.ssabangpalbang.inquiry.response.InquiryResponseCode;
import com.ssafy.ssabangpalbang.inquiry.service.InquiryCapabilitiesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/advertising/inquiries/capabilities")
@Tag(name = "상담 문의 사용 가능 여부", description = "앱 JWT 필수. 현재 실제 접수·전달·과금은 모두 비활성입니다.")
public class InquiryCapabilitiesController {
    private final InquiryCapabilitiesService service;

    @GetMapping
    @Operation(summary = "상담 문의 비활성 계약 조회", description = "항상 DISABLED/no-store. 모든 query parameter를 거부하며 접수·동의 증빙을 생성하지 않습니다.")
    public ResponseEntity<ApiResponse<InquiryCapabilitiesResponse>> get(
            @RequestParam MultiValueMap<String, String> parameters) {
        if (!parameters.isEmpty()) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(InquiryResponseCode.INQUIRY_CAPABILITIES_SUCCESS, service.disabled()));
    }
}
