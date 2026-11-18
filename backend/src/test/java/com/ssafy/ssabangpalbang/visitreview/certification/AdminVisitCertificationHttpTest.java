package com.ssafy.ssabangpalbang.visitreview.certification;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.Source;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationOverrideRequest;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationResponse;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BE-073 관리자 임장 인증 API의 권한(REVIEW)·세션·CSRF·입력 검증. 실제 관리자 보안 체인을 쓰고 서비스만 가짜로 둔다. */
@WebMvcTest(AdminVisitCertificationController.class)
@Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, GlobalExceptionHandler.class})
class AdminVisitCertificationHttpTest {

    static final String SESSION = "session-token";
    static final String CSRF = "csrf-token";
    static final String BODY = """
            {"memberId": 12, "apartmentId": 3, "action": "REVOKE", "reason": "대리 참여 확인"}
            """;

    @Autowired MockMvc mockMvc;

    @MockitoBean JwtTokenProvider jwtTokenProvider;
    @MockitoBean AdminSessionStore sessionStore;
    @MockitoBean AdminAccountRepository adminAccountRepository;
    @MockitoBean AdminVisitCertificationService service;

    @BeforeEach
    void session() {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(7L));
    }

    @Test
    void 세션이_없으면_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/review/visit-certifications").param("memberId", "12").param("apartmentId", "3"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void 앱_JWT로는_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/review/visit-certifications")
                        .param("memberId", "12").param("apartmentId", "3")
                        .header("Authorization", "Bearer app-access-token"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service, jwtTokenProvider);
    }

    @Test
    void REVIEW_권한이_없으면_403이다() throws Exception {
        admin(AdminPermission.COMMUNITY, AdminPermission.APARTMENT);

        mockMvc.perform(authorized(get("/api/v1/admin/review/visit-certifications")
                        .param("memberId", "12").param("apartmentId", "3")))
                .andExpect(status().isForbidden());
        mockMvc.perform(authorized(overrideRequest(BODY)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void CSRF가_없으면_보정은_403이다() throws Exception {
        admin(AdminPermission.REVIEW);

        mockMvc.perform(overrideRequest(BODY).cookie(new Cookie(SESSION_COOKIE_NAME, SESSION)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void REVIEW_권한이면_조회하고_응답은_저장하지_않는다() throws Exception {
        admin(AdminPermission.REVIEW);
        when(service.view(any(), any(), eq(12L), eq(3L))).thenReturn(response(true, Source.PARTICIPATION));

        mockMvc.perform(authorized(get("/api/v1/admin/review/visit-certifications")
                        .param("memberId", "12").param("apartmentId", "3")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("ADMIN_VISIT_CERTIFICATION_VIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.certified").value(true))
                .andExpect(jsonPath("$.data.source").value("PARTICIPATION"));
    }

    @Test
    void 보정은_로그인한_관리자와_요청을_서비스에_넘긴다() throws Exception {
        admin(AdminPermission.REVIEW);
        when(service.override(any(), any(), any())).thenReturn(response(false, Source.ADMIN_REVOKE));

        mockMvc.perform(authorized(overrideRequest(BODY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_VISIT_CERTIFICATION_OVERRIDE_SUCCESS"))
                .andExpect(jsonPath("$.data.source").value("ADMIN_REVOKE"));

        ArgumentCaptor<AdminPrincipal> principal = ArgumentCaptor.forClass(AdminPrincipal.class);
        ArgumentCaptor<AdminVisitCertificationOverrideRequest> request =
                ArgumentCaptor.forClass(AdminVisitCertificationOverrideRequest.class);
        verify(service).override(principal.capture(), any(), request.capture());
        assertThat(principal.getValue().adminId()).isEqualTo(7L);
        assertThat(request.getValue().action()).isEqualTo(VisitCertificationAction.REVOKE);
    }

    @Test
    void 사유가_없거나_500자를_넘거나_동작이_틀리면_400이다() throws Exception {
        admin(AdminPermission.REVIEW);

        mockMvc.perform(authorized(overrideRequest("""
                        {"memberId": 12, "apartmentId": 3, "action": "GRANT", "reason": " "}
                        """)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(authorized(overrideRequest("""
                        {"memberId": 12, "apartmentId": 3, "action": "GRANT", "reason": "%s"}
                        """.formatted("가".repeat(501)))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(authorized(overrideRequest("""
                        {"memberId": 12, "apartmentId": 3, "action": "DELETE", "reason": "확인"}
                        """)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(authorized(get("/api/v1/admin/review/visit-certifications")
                        .param("memberId", "0").param("apartmentId", "3")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    private void admin(AdminPermission first, AdminPermission... rest) {
        AdminAccount account = AdminAccount.create("admin", "hash", "운영자", Set.copyOf(EnumSet.of(first, rest)));
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(7L)).thenReturn(Optional.of(account));
    }

    private static AdminVisitCertificationResponse response(boolean certified, Source source) {
        return new AdminVisitCertificationResponse(12L, 3L, certified, source, true, List.of(), List.of(), true);
    }

    private static MockHttpServletRequestBuilder overrideRequest(String body) {
        return post("/api/v1/admin/review/visit-certifications/overrides")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie(SESSION_COOKIE_NAME, SESSION), new Cookie("XSRF-TOKEN", CSRF))
                .header("X-XSRF-TOKEN", CSRF);
    }
}
