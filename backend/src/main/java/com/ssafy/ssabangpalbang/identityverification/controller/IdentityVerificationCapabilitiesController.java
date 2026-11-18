package com.ssafy.ssabangpalbang.identityverification.controller;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.identityverification.dto.IdentityVerificationCapabilitiesResponse;
import com.ssafy.ssabangpalbang.identityverification.response.IdentityVerificationResponseCode;
import com.ssafy.ssabangpalbang.identityverification.service.IdentityVerificationCapabilitiesService;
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
@RequestMapping("/api/v1/identity-verifications/capabilities")
@Tag(name = "본인확인 사용 가능 여부", description = "앱 JWT 필수. 실제 본인확인·거주 인증은 미출시입니다.")
public class IdentityVerificationCapabilitiesController {
    private final IdentityVerificationCapabilitiesService service;

    @GetMapping
    @Operation(summary = "본인확인 사용 가능 여부", description = "기본 DISABLED/no-store. 승인된 서버 설정만 반영하며 모든 query parameter를 거부합니다. 이 조회는 인증 요청·결과를 생성하지 않습니다.")
    public ResponseEntity<ApiResponse<IdentityVerificationCapabilitiesResponse>> get(
            @RequestParam MultiValueMap<String, String> parameters) {
        if (!parameters.isEmpty()) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(IdentityVerificationResponseCode.IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS,
                        service.capabilities()));
    }
}
