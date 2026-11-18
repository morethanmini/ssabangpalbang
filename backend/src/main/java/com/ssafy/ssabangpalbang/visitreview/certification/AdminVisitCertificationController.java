package com.ssafy.ssabangpalbang.visitreview.certification;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.security.PublicEndpointRateLimitFilter;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationOverrideRequest;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 스터디 임장 인증 확인·보정(BE-073 2단계, PM-025 #8). {@code /api/v1/admin/review/**}라 REVIEW 권한·관리자 세션·
 * CSRF는 기존 관리자 보안 규칙이 검사한다. 관리자 화면은 FE-039(220).
 */
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin/review/visit-certifications")
@Tag(name = "관리자 임장 인증 보정", description = "BE-073. 실제 참여 근거 확인과 사유를 남기는 인정·회수·해제")
public class AdminVisitCertificationController {

    private final AdminVisitCertificationService service;

    @GetMapping
    @Operation(
            summary = "회원·단지 임장 인증 확인",
            description = "현재 판정과 출처, GPS 반경 검증을 통과해 끝까지 참여한 임장 기록(좌표 없음), 보정 이력을 준다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "ID가 1 미만"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "REVIEW 권한 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "회원 또는 아파트 없음")
    })
    public ResponseEntity<ApiResponse<AdminVisitCertificationResponse>> view(
            @AuthenticationPrincipal AdminPrincipal admin,
            @RequestParam @Positive Long memberId,
            @RequestParam @Positive Long apartmentId,
            HttpServletRequest httpRequest
    ) {
        return noStore(
                service.view(admin, PublicEndpointRateLimitFilter.clientIp(httpRequest), memberId, apartmentId),
                Code.VIEW_SUCCESS
        );
    }

    @PostMapping("/overrides")
    @Operation(
            summary = "임장 인증 인정·회수·해제",
            description = "계산값을 덮는 보정 행을 사유와 함께 추가한다(수정·삭제 없음). 지금 효력이 있는 보정과 같은 동작을 "
                    + "다시 보내면 새 행 없이 현재 상태를 돌려준다. CLEAR는 보정을 끄고 실제 참여 기록으로 판정한다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "보정 반영(또는 변경 없음)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "사유 없음·500자 초과·잘못된 동작"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "REVIEW 권한 없음·CSRF 누락"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "회원 또는 아파트 없음, 탈퇴(유예 포함) 회원")
    })
    public ResponseEntity<ApiResponse<AdminVisitCertificationResponse>> override(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody AdminVisitCertificationOverrideRequest request,
            HttpServletRequest httpRequest
    ) {
        return noStore(
                service.override(admin, PublicEndpointRateLimitFilter.clientIp(httpRequest), request),
                Code.OVERRIDE_SUCCESS
        );
    }

    private static ResponseEntity<ApiResponse<AdminVisitCertificationResponse>> noStore(
            AdminVisitCertificationResponse body,
            Code code
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(code, body));
    }

    private enum Code implements ResponseCode {
        VIEW_SUCCESS("ADMIN_VISIT_CERTIFICATION_VIEW_SUCCESS", "임장 인증 정보를 조회했습니다."),
        OVERRIDE_SUCCESS("ADMIN_VISIT_CERTIFICATION_OVERRIDE_SUCCESS", "임장 인증 보정을 반영했습니다.");

        private final String code;
        private final String message;

        Code(String code, String message) {
            this.code = code;
            this.message = message;
        }

        @Override
        public String getCode() {
            return code;
        }

        @Override
        public String getMessage() {
            return message;
        }
    }
}
