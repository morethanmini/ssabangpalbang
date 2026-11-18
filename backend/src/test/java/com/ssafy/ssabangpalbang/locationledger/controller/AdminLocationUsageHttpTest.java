package com.ssafy.ssabangpalbang.locationledger.controller;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.locationledger.config.LocationLedgerProperties;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentSnapshot;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationLedgerViewAction;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationLedgerViewAudit;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationLedgerViewAuditRepository;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationUsageRecordRepository;
import com.ssafy.ssabangpalbang.locationledger.service.LocationLedgerAuditRecorder;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageQueryService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-032 관리자 원장 열람(Q6=A). 실제 관리자 보안 체인·조회 서비스·감사 기록기를 쓰고 리포지토리만 가짜로 둔다.
 * 지정 관리자는 7번이다.
 */
@WebMvcTest(AdminLocationUsageController.class)
@Import({
        AuthSecurityConfiguration.class,
        AdminSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        LocationUsageQueryService.class,
        LocationLedgerAuditRecorder.class,
        AdminLocationUsageHttpTest.Config.class
})
@TestPropertySource(properties = "ssabangpalbang.location-ledger.viewer-admin-ids=7")
class AdminLocationUsageHttpTest {

    static final String SESSION = "session-token";
    static final String CSRF = "csrf-token";
    static final String PATH = "/api/v1/admin/review/location-usage";

    @TestConfiguration
    @EnableConfigurationProperties(LocationLedgerProperties.class)
    static class Config {
    }

    @Autowired MockMvc mockMvc;

    @MockitoBean JwtTokenProvider jwtTokenProvider;
    @MockitoBean AdminSessionStore sessionStore;
    @MockitoBean AdminAccountRepository adminAccountRepository;
    @MockitoBean LocationLedgerViewAuditRepository auditLogRepository;
    @MockitoBean LocationUsageRecordRepository recordRepository;

    @BeforeEach
    void session() {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(7L));
    }

    @Test
    void 앱_회원_JWT로는_401이고_원장을_읽지_않는다() throws Exception {
        String body = mockMvc.perform(get(PATH + "?memberId=1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token"))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("FIELD_VISIT_START_CHECK");
        verifyNoInteractions(jwtTokenProvider, recordRepository, auditLogRepository);
    }

    @Test
    void REVIEW_권한이_없으면_필터에서_403이고_감사_행이_없다() throws Exception {
        admin(7L, AdminPermission.COMMUNITY);

        mockMvc.perform(authorized(get(PATH + "?memberId=1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        verifyNoInteractions(recordRepository, auditLogRepository);
    }

    @Test
    void 지정되지_않은_REVIEW_관리자는_403이고_거부_감사_행이_남는다() throws Exception {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(5L));
        admin(5L, AdminPermission.REVIEW);

        mockMvc.perform(authorized(get(PATH + "?memberId=42")).with(remoteAddr("203.0.113.5")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LOCATION_LEDGER_VIEWER_REQUIRED"))
                .andExpect(jsonPath("$.data").doesNotExist());

        LocationLedgerViewAudit log = savedAudit();
        assertThat(log.getAdminAccountId()).isEqualTo(5L);
        assertThat(log.getLoginId()).isEqualTo("admin5");
        assertThat(log.getAction()).isEqualTo(LocationLedgerViewAction.LOCATION_LEDGER_VIEW_DENIED);
        assertThat(log.getTargetMemberId()).isEqualTo(42L);
        assertThat(log.getIpAddress()).isEqualTo("203.0.113.5");
        verifyNoInteractions(recordRepository);
    }

    @Test
    void 지정_관리자는_200과_no_store로_회원_기록을_받고_열람_감사_행이_남는다() throws Exception {
        admin(7L, AdminPermission.REVIEW);
        LocationUsageRecord record = LocationUsageRecord.use(
                42L, LocationUsagePurpose.HOME_WEATHER, LocationUsageOutcome.USED, null, null,
                LocationConsentSnapshot.none(), Instant.parse("2026-11-04T01:00:00Z"));
        ReflectionTestUtils.setField(record, "id", 9L);
        Page<LocationUsageRecord> page = new PageImpl<>(List.of(record), PageRequest.of(0, 20), 1);
        when(recordRepository.findByMemberId(eq(42L), any())).thenReturn(page);

        mockMvc.perform(authorized(get(PATH + "?memberId=42")).with(remoteAddr("203.0.113.7")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("ADMIN_LOCATION_USAGE_RETRIEVED"))
                .andExpect(jsonPath("$.data.content[0].memberId").value(42))
                .andExpect(jsonPath("$.data.content[0].recordId").value(9))
                .andExpect(jsonPath("$.data.content[0].purpose").value("HOME_WEATHER"));

        LocationLedgerViewAudit log = savedAudit();
        assertThat(log.getAdminAccountId()).isEqualTo(7L);
        assertThat(log.getAction()).isEqualTo(LocationLedgerViewAction.LOCATION_LEDGER_VIEWED);
        assertThat(log.getTargetMemberId()).isEqualTo(42L);
    }

    @Test
    void 없는_회원은_200_빈_목록이고_감사_행은_남는다() throws Exception {
        admin(7L, AdminPermission.REVIEW);
        when(recordRepository.findByMemberId(eq(999L), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(authorized(get(PATH + "?memberId=999")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        assertThat(savedAudit().getAction()).isEqualTo(LocationLedgerViewAction.LOCATION_LEDGER_VIEWED);
    }

    @Test
    void memberId가_없거나_1_미만이면_400이고_감사_행이_없다() throws Exception {
        admin(7L, AdminPermission.REVIEW);

        mockMvc.perform(authorized(get(PATH)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        mockMvc.perform(authorized(get(PATH + "?memberId=0")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(authorized(get(PATH + "?memberId=1&size=51")))
                .andExpect(status().isBadRequest());
        verify(auditLogRepository, never()).save(any());
        verifyNoInteractions(recordRepository);
    }

    private LocationLedgerViewAudit savedAudit() {
        ArgumentCaptor<LocationLedgerViewAudit> captor = ArgumentCaptor.forClass(LocationLedgerViewAudit.class);
        verify(auditLogRepository).save(captor.capture());
        return captor.getValue();
    }

    private void admin(Long id, AdminPermission permission) {
        AdminAccount account = AdminAccount.create("admin" + id, "hash", "운영자", Set.copyOf(EnumSet.of(permission)));
        ReflectionTestUtils.setField(account, "id", id);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(id)).thenReturn(Optional.of(account));
    }

    private static MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie(SESSION_COOKIE_NAME, SESSION), new Cookie("XSRF-TOKEN", CSRF))
                .header("X-XSRF-TOKEN", CSRF);
    }

    private static RequestPostProcessor remoteAddr(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }
}
