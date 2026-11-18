package com.ssafy.ssabangpalbang.residenceevidence.controller;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.security.PublicEndpointRateLimitFilter;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.residenceevidence.code.ResidenceEvidenceSuccessCode;
import com.ssafy.ssabangpalbang.residenceevidence.dto.response.ResidenceEvidenceViewUrlResponse;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceViewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 거주 증빙 열람 URL 발급(INF-007/221). {@code /api/v1/admin/review/**}라 REVIEW 권한은 경로 규칙이 검사하고,
 * 지정 관리자(allowlist)는 서비스가 다시 검사한다. 회원이 증빙을 다시 내려받는 경로는 두지 않는다(PM-010:28).
 */
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin/review/residence-evidence-files")
@Tag(name = "관리자 거주 증빙 열람", description = "INF-007(221). 관리자 세션·CSRF 전용. 기능 스위치 기본 꺼짐(503).")
public class AdminResidenceEvidenceController {

    private final ResidenceEvidenceViewService viewService;

    @PostMapping("/{fileId}/view-url")
    @Operation(
            summary = "증빙 열람 URL 발급",
            description = "지정 심사 관리자에게 5분 이하 서명 GET URL을 준다. 발급과 지정 밖 관리자의 거부를 "
                    + "열람 기록에 남긴다. 응답은 Cache-Control: no-store."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "열람 URL 발급"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "fileId가 1 미만"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "403",
                    description = "REVIEW 권한 없음·CSRF 누락(FORBIDDEN) 또는 지정 관리자 아님(RESIDENCE_EVIDENCE_REVIEWER_REQUIRED)"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "증빙 없음·업로드 미확인·파기됨·파기 시각 지남"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "503",
                    description = "기능 꺼짐 또는 저장소 장애·계약 위반"
            )
    })
    public ResponseEntity<ApiResponse<ResidenceEvidenceViewUrlResponse>> issueViewUrl(
            @PathVariable @Positive Long fileId,
            @AuthenticationPrincipal AdminPrincipal admin,
            HttpServletRequest request
    ) {
        ResidenceEvidenceViewUrlResponse response = viewService.issueViewUrl(
                admin,
                PublicEndpointRateLimitFilter.clientIp(request),
                fileId
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(ResidenceEvidenceSuccessCode.RESIDENCE_EVIDENCE_VIEW_URL_ISSUED, response));
    }
}
