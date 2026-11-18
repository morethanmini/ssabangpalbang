package com.ssafy.ssabangpalbang.metrics;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.TestPropertySource;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers={ServiceMetricsController.class,AdminServiceMetricsController.class})
@Import({AuthSecurityConfiguration.class,AdminSecurityConfiguration.class,GlobalExceptionHandler.class})
@TestPropertySource(properties="app.metrics.consent-notice=synthetic approved notice")
class ServiceMetricsHttpTest {
    @Autowired MockMvc mvc;
    @MockitoBean ServiceMetricsService service;
    @MockitoBean AdminBmAccessService access;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean AdminAccountRepository accounts;
    @MockitoBean AdminSessionStore sessions;
    @MockitoBean MetricsPolicy policy;
    @MockitoBean com.ssafy.ssabangpalbang.businessmetrics.PerformancePolicy ads;
    @Test void consentReadRequiresTokenAndReturnsOnlyOwnApprovedState() throws Exception {
        mvc.perform(get("/api/v1/metrics/consent")).andExpect(status().isUnauthorized());
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        mvc.perform(get("/api/v1/metrics/consent").header("Authorization","Bearer app-token"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.available").value(false)).andExpect(jsonPath("$.data.consented").value(false));
    }
    @Test void appJwtCannotReadAdminMetrics() throws Exception {
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        mvc.perform(get("/api/v1/admin/bm/metrics?from=2026-10-30&to=2026-10-31").header("Authorization","Bearer app-token"))
                .andExpect(status().isUnauthorized());
    }
    @Test void outdatedConsentIsShownAsRevocableButNotCurrent() throws Exception {
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        when(policy.ready()).thenReturn(true);when(policy.consentVersion()).thenReturn("v2");when(policy.retentionDays()).thenReturn(7);
        when(service.storedConsentVersion(7L)).thenReturn("v1");
        mvc.perform(get("/api/v1/metrics/consent").header("Authorization","Bearer app-token"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.available").value(true))
            .andExpect(jsonPath("$.data.consented").value(false)).andExpect(jsonPath("$.data.hasStoredConsent").value(true))
            .andExpect(jsonPath("$.data.version").value("v2")).andExpect(jsonPath("$.data.notice").value("synthetic approved notice"));
    }
    @Test void appEndpointNeedsAuthenticationAndDoesNotCacheConsent() throws Exception {
        mvc.perform(delete("/api/v1/metrics/consent")).andExpect(status().isUnauthorized());
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        mvc.perform(delete("/api/v1/metrics/consent").header("Authorization","Bearer app-token"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void replayConflictHasStable409Code() throws Exception {
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        when(service.recordClient(eq(7L),any())).thenThrow(new BusinessException(ErrorCode.METRICS_REQUEST_CONFLICT));
        mvc.perform(post("/api/v1/metrics/events").header("Authorization","Bearer app-token")
                        .contentType("application/json").content("{\"eventId\":\"01234567-89ab-cdef-0123-456789abcdef\",\"type\":\"APP_RETURN\",\"resourceKind\":\"GENERAL\",\"placement\":\"APP\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("METRICS_REQUEST_CONFLICT"));
    }
}
