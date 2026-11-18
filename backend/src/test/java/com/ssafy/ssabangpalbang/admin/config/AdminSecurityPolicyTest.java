package com.ssafy.ssabangpalbang.admin.config;

import com.ssafy.ssabangpalbang.admin.controller.AdminAuthController;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.dto.response.AdminSessionResponse;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.admin.service.AdminAuthService;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-071 인수 조건 — 앱 토큰은 관리자 API에서 거부되고 유효한 관리자 웹 세션만 허용된다. 권한별 거부·CSRF·정지 반영.
 */
@WebMvcTest({AdminAuthController.class, AdminSecurityProbeController.class})
@Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class})
class AdminSecurityPolicyTest {

    private static final String SESSION = "session-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AdminSessionStore sessionStore;

    @MockitoBean
    private AdminAccountRepository adminAccountRepository;

    @MockitoBean
    private AdminAuthService adminAuthService;

    @Test
    void 세션이_없으면_관리자_API는_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_ACCESS_TOKEN_INVALID"));
        mockMvc.perform(get("/api/v1/admin/bm/probe"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 앱_Access_Token으로는_관리자_API를_쓸_수_없다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/bm/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 권한이_있는_경로만_허용하고_다른_권한_경로와_규칙_밖_경로는_403이다() throws Exception {
        loggedIn(admin(AdminAccountStatus.ACTIVE, AdminPermission.BM));

        mockMvc.perform(get("/api/v1/admin/bm/probe").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(content().string("7"));
        mockMvc.perform(get("/api/v1/admin/community/probe").cookie(sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(get("/api/v1/admin/unknown/probe").cookie(sessionCookie()))
                .andExpect(status().isForbidden());
    }

    @Test
    void 정지된_관리자는_세션이_남아_있어도_다음_요청부터_401이다() throws Exception {
        loggedIn(admin(AdminAccountStatus.DISABLED, AdminPermission.BM));

        mockMvc.perform(get("/api/v1/admin/bm/probe").cookie(sessionCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 만료되거나_로그아웃한_세션은_401이다() throws Exception {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/admin/auth/me").cookie(sessionCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 변경_요청은_XSRF_토큰이_없으면_403이고_쿠키_값을_헤더로_보내면_통과한다() throws Exception {
        loggedIn(admin(AdminAccountStatus.ACTIVE, AdminPermission.BM));

        mockMvc.perform(post("/api/v1/admin/bm/probe").cookie(sessionCookie()))
                .andExpect(status().isForbidden());

        MvcResult first = mockMvc.perform(get("/api/v1/admin/auth/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrf = first.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        assertThat(xsrf.isHttpOnly()).isFalse();
        // 브라우저는 같은 이름의 Set-Cookie 중 마지막 것을 쓴다 — 인증 직후 토큰을 지우는 헤더가 뒤따르면 안 된다.
        assertThat(first.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .filteredOn(header -> header.startsWith("XSRF-TOKEN="))
                .singleElement()
                .asString()
                .doesNotContain("Max-Age=0");

        mockMvc.perform(post("/api/v1/admin/bm/probe")
                        .cookie(sessionCookie(), xsrf)
                        .header("X-XSRF-TOKEN", xsrf.getValue()))
                .andExpect(status().isOk())
                // 인증된 요청마다 토큰을 바꾸지 않는다 — 관리자 웹이 연달아 보내는 변경 요청이 같은 토큰을 쓴다.
                .andExpect(result -> assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                        .noneMatch(header -> header.startsWith("XSRF-TOKEN=")));
    }

    /**
     * INF-007(221) 같은 출처 계약 — 관리자 웹 정적 페이지는 /admin/ 아래에서 서빙되므로 XSRF-TOKEN이
     * Path=/ 이어야 페이지 JS가 읽을 수 있다. 세션 쿠키(Path=/api/v1/admin)와 다르다.
     */
    @Test
    void XSRF_쿠키는_관리자_웹_경로에서_읽히도록_Path가_루트이고_Secure_Strict다() throws Exception {
        loggedIn(admin(AdminAccountStatus.ACTIVE, AdminPermission.BM));

        MvcResult result = mockMvc.perform(get("/api/v1/admin/auth/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(setCookie(result, "XSRF-TOKEN"))
                .containsPattern("; Path=/(;|$)")
                .contains("Secure")
                .doesNotContain("HttpOnly")
                .doesNotContain("Domain=");
        // CookieCsrfTokenRepository는 SameSite를 Cookie 속성으로 싣는다. MockMvc의 Set-Cookie 문자열은 이 속성을
        // 그리지 않으므로(Tomcat은 그린다) 쿠키 객체에서 확인한다.
        Cookie xsrf = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        assertThat(xsrf.getPath()).isEqualTo("/");
        assertThat(xsrf.getSecure()).isTrue();
        assertThat(xsrf.isHttpOnly()).isFalse();
        assertThat(xsrf.getAttribute("SameSite")).isEqualTo("Strict");
    }

    @Test
    void 로그인은_세션_없이_CSRF_없이_호출되고_HttpOnly_Secure_Strict_세션_쿠키를_준다() throws Exception {
        when(adminAuthService.login(eq("admin"), eq("password"), any()))
                .thenReturn(new AdminAuthService.AdminLogin(
                        "new-session",
                        new AdminSessionResponse(7L, "운영자", List.of(AdminPermission.BM))
                ));

        mockMvc.perform(post("/api/v1/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"loginId": "admin", "password": "password"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminId").value(7))
                .andExpect(jsonPath("$.data.name").value("운영자"))
                .andExpect(jsonPath("$.data.permissions[0]").value("BM"))
                .andExpect(result -> assertThat(setCookie(result, SESSION_COOKIE_NAME))
                        .contains(SESSION_COOKIE_NAME + "=new-session")
                        .contains("Path=/api/v1/admin")
                        .contains("HttpOnly")
                        .contains("Secure")
                        .contains("SameSite=Strict")
                        .doesNotContain("Max-Age"));
    }

    @Test
    void 내_정보는_관리자_웹_AdminSession_모양으로_돌려준다() throws Exception {
        loggedIn(admin(AdminAccountStatus.ACTIVE, AdminPermission.REVIEW, AdminPermission.BM));

        mockMvc.perform(get("/api/v1/admin/auth/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminId").value(7))
                .andExpect(jsonPath("$.data.name").value("운영자"))
                .andExpect(jsonPath("$.data.permissions[0]").value("BM"))
                .andExpect(jsonPath("$.data.permissions[1]").value("REVIEW"));
    }

    @Test
    void 로그아웃은_세션을_폐기하고_쿠키를_지운다() throws Exception {
        loggedIn(admin(AdminAccountStatus.ACTIVE, AdminPermission.BM));
        Cookie xsrf = mockMvc.perform(get("/api/v1/admin/auth/me").cookie(sessionCookie()))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");

        mockMvc.perform(post("/api/v1/admin/auth/logout")
                        .cookie(sessionCookie(), xsrf)
                        .header("X-XSRF-TOKEN", xsrf.getValue()))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(setCookie(result, SESSION_COOKIE_NAME))
                        .contains(SESSION_COOKIE_NAME + "=;")
                        .contains("Max-Age=0"));

        verify(adminAuthService).logout(any(AdminPrincipal.class), eq(SESSION), any());
    }

    private static String setCookie(MvcResult result, String name) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(header -> header.startsWith(name + "="))
                .findFirst()
                .orElseThrow();
    }

    private void loggedIn(AdminAccount account) {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(7L));
        when(adminAccountRepository.findById(7L)).thenReturn(Optional.of(account));
    }

    private static AdminAccount admin(AdminAccountStatus status, AdminPermission... permissions) {
        AdminAccount account = AdminAccount.create(
                "admin",
                "hash",
                "운영자",
                Set.copyOf(EnumSet.of(permissions[0], permissions))
        );
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", status);
        return account;
    }

    private static Cookie sessionCookie() {
        return new Cookie(SESSION_COOKIE_NAME, SESSION);
    }
}

@RestController
class AdminSecurityProbeController {

    @GetMapping({
            "/api/v1/admin/bm/probe",
            "/api/v1/admin/community/probe",
            "/api/v1/admin/unknown/probe"
    })
    String read(@AuthenticationPrincipal AdminPrincipal principal) {
        return principal.adminId().toString();
    }

    @PostMapping("/api/v1/admin/bm/probe")
    String write() {
        return "ok";
    }
}
