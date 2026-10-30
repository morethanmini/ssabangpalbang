package com.ssafy.ssabangpalbang.residenceevidence;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.residenceevidence.controller.AdminResidenceEvidenceController;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceAccessLogRepository;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceFileRepository;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceAuditRecorder;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceViewService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * INF-007(221) B-1 — 기본 설정(운영과 같음, 증빙 키 없음)에서는 지정 관리자여도 503이고 열람 기록이 없다.
 * allowlist도 비어 있지만 기능 스위치가 먼저라 403이 아니라 503이다.
 */
@WebMvcTest(AdminResidenceEvidenceController.class)
@Import({
        AuthSecurityConfiguration.class,
        AdminSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        ResidenceEvidenceViewService.class,
        ResidenceEvidenceAuditRecorder.class,
        AdminResidenceEvidenceHttpTest.Config.class
})
class AdminResidenceEvidenceDisabledHttpTest {

    @Autowired MockMvc mockMvc;

    @MockitoBean JwtTokenProvider jwtTokenProvider;
    @MockitoBean AdminSessionStore sessionStore;
    @MockitoBean AdminAccountRepository adminAccountRepository;
    @MockitoBean ResidenceEvidenceFileRepository fileRepository;
    @MockitoBean ResidenceEvidenceAccessLogRepository accessLogRepository;
    @MockitoBean ResidenceEvidenceStorage storage;

    @Test
    void B1_기능이_꺼져_있으면_503이고_기록이_없다() throws Exception {
        when(sessionStore.touch("session-token")).thenReturn(Optional.of(7L));
        AdminAccount account = AdminAccount.create(
                "admin", "hash", "운영자", Set.copyOf(EnumSet.of(AdminPermission.REVIEW)));
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(7L)).thenReturn(Optional.of(account));

        mockMvc.perform(post("/api/v1/admin/review/residence-evidence-files/12/view-url")
                        .cookie(new Cookie(SESSION_COOKIE_NAME, "session-token"), new Cookie("XSRF-TOKEN", "csrf"))
                        .header("X-XSRF-TOKEN", "csrf"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("RESIDENCE_EVIDENCE_UNAVAILABLE"));
        verifyNoInteractions(accessLogRepository, storage, fileRepository);
    }
}
