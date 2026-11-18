package com.ssafy.ssabangpalbang.admin.controller;

import com.ssafy.ssabangpalbang.admin.code.AdminAuthSuccessCode;
import com.ssafy.ssabangpalbang.admin.dto.request.AdminLoginRequest;
import com.ssafy.ssabangpalbang.admin.dto.response.AdminSessionResponse;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.admin.service.AdminAuthService;
import com.ssafy.ssabangpalbang.auth.security.PublicEndpointRateLimitFilter;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;

/**
 * 관리자 웹 전용 로그인·세션(BE-071). 앱 로그인(/api/v1/auth)과 별개이며 앱 토큰으로는 쓸 수 없다.
 *
 * <p>세션 쿠키는 {@code HttpOnly}·{@code Secure}·{@code SameSite=Strict}, 경로 {@code /api/v1/admin}이고
 * 브라우저를 닫으면 사라진다. 변경 요청은 {@code XSRF-TOKEN} 쿠키 값을 {@code X-XSRF-TOKEN} 헤더로 보내야 한다(로그인 제외).
 */
@RestController
@RequestMapping("/api/v1/admin/auth")
@RequiredArgsConstructor
public class AdminAuthController {

    private static final String SESSION_COOKIE_PATH = "/api/v1/admin";

    private final AdminAuthService adminAuthService;

    @PostMapping("/login")
    @Operation(
            summary = "관리자 로그인",
            description = "관리자 아이디·비밀번호를 확인하고 관리자 세션 쿠키를 발급한다."
                    + " 같은 아이디로 연속 실패하면 일정 시간 잠긴다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "로그인 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "아이디·비밀번호 불일치 또는 정지된 계정"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "연속 실패로 잠김 또는 요청 횟수 초과")
    })
    public ApiResponse<AdminSessionResponse> login(
            @Valid @RequestBody AdminLoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        AdminAuthService.AdminLogin login = adminAuthService.login(
                request.loginId(),
                request.password(),
                PublicEndpointRateLimitFilter.clientIp(httpRequest)
        );
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                sessionCookie(login.sessionToken(), null).toString()
        );
        return ApiResponse.success(AdminAuthSuccessCode.LOGIN_SUCCESS, login.session());
    }

    @GetMapping("/me")
    @Operation(summary = "관리자 세션 확인", description = "세션이 없거나 만료됐으면 401.")
    public ApiResponse<AdminSessionResponse> me(
            @AuthenticationPrincipal AdminPrincipal principal
    ) {
        return ApiResponse.success(
                AdminAuthSuccessCode.SESSION_FOUND,
                AdminSessionResponse.from(principal)
        );
    }

    @PostMapping("/logout")
    @Operation(summary = "관리자 로그아웃", description = "세션을 폐기한다. 같은 쿠키로 다시 요청하면 401.")
    public ApiResponse<Void> logout(
            @AuthenticationPrincipal AdminPrincipal principal,
            @CookieValue(SESSION_COOKIE_NAME) String sessionToken,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        adminAuthService.logout(
                principal,
                sessionToken,
                PublicEndpointRateLimitFilter.clientIp(httpRequest)
        );
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                sessionCookie("", Duration.ZERO).toString()
        );
        return ApiResponse.success(AdminAuthSuccessCode.LOGOUT_SUCCESS);
    }

    /** maxAge가 null이면 브라우저를 닫을 때 사라지는 쿠키다. */
    private static ResponseCookie sessionCookie(String value, Duration maxAge) {
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(SESSION_COOKIE_NAME, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(SESSION_COOKIE_PATH);
        if (maxAge != null) {
            builder.maxAge(maxAge);
        }
        return builder.build();
    }
}
