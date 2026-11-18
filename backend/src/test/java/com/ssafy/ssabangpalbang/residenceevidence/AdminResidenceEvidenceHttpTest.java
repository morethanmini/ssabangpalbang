package com.ssafy.ssabangpalbang.residenceevidence;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.media.controller.MediaController;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.service.MediaService;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import com.ssafy.ssabangpalbang.residenceevidence.controller.AdminResidenceEvidenceController;
import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceAccessAction;
import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceAccessLog;
import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceFile;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.ViewUrl;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceAccessLogRepository;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceFileRepository;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceAuditRecorder;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceViewService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * INF-007(221) B4·B6 — 관리자 증빙 열람 URL API의 I/O B-1~B-9와 회원 미디어 API 격리(B-18).
 * 실제 관리자 보안 체인·열람 서비스·기록기를 쓰고 저장소·리포지토리만 가짜로 둔다.
 */
@WebMvcTest({AdminResidenceEvidenceController.class, MediaController.class})
@Import({
        AuthSecurityConfiguration.class,
        AdminSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        ResidenceEvidenceViewService.class,
        ResidenceEvidenceAuditRecorder.class,
        AdminResidenceEvidenceHttpTest.Config.class
})
@TestPropertySource(properties = {
        "ssabangpalbang.residence-evidence.enabled=true",
        "ssabangpalbang.residence-evidence.gateway.base-url=https://evidence-gateway.example.test",
        "ssabangpalbang.residence-evidence.gateway.token=unit-evidence-token",
        "ssabangpalbang.residence-evidence.storage-hosts=evidence-bucket.example.test",
        "ssabangpalbang.residence-evidence.reviewer-admin-ids=7",
        "ssabangpalbang.residence-evidence.destruction.enabled=true"
})
class AdminResidenceEvidenceHttpTest {

    static final Instant NOW = Instant.parse("2026-10-30T04:00:00Z");
    static final String SESSION = "session-token";
    static final String CSRF = "csrf-token";
    static final String VIEW_URL = "https://evidence-bucket.example.test/o?X-Amz-Signature=fake-sig";
    static final String OBJECT_KEY = "residence-evidence/final/object-12";

    @TestConfiguration
    @EnableConfigurationProperties(ResidenceEvidenceProperties.class)
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired MockMvc mockMvc;

    @MockitoBean JwtTokenProvider jwtTokenProvider;
    @MockitoBean AdminSessionStore sessionStore;
    @MockitoBean AdminAccountRepository adminAccountRepository;
    @MockitoBean ResidenceEvidenceFileRepository fileRepository;
    @MockitoBean ResidenceEvidenceAccessLogRepository accessLogRepository;
    @MockitoBean ResidenceEvidenceStorage storage;
    @MockitoBean MediaService mediaService;

    @BeforeEach
    void session() {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(7L));
    }

    @Test
    void B2_세션이_없으면_401이고_기록이_없다() throws Exception {
        mockMvc.perform(viewUrl(12).cookie(csrfCookie()).header("X-XSRF-TOKEN", CSRF))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_ACCESS_TOKEN_INVALID"));
        verifyNoInteractions(accessLogRepository, storage, fileRepository);
    }

    @Test
    void B3_앱_JWT로는_401이다() throws Exception {
        mockMvc.perform(viewUrl(12)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token")
                        .cookie(csrfCookie())
                        .header("X-XSRF-TOKEN", CSRF))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(jwtTokenProvider, accessLogRepository, storage);
    }

    @Test
    void B4_REVIEW_권한이_없으면_필터에서_403이고_기록이_없다() throws Exception {
        admin(7L, AdminPermission.COMMUNITY);

        mockMvc.perform(authorized(viewUrl(12)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        verifyNoInteractions(accessLogRepository, storage, fileRepository);
    }

    @Test
    void B5_CSRF_헤더가_없으면_403이다() throws Exception {
        admin(7L, AdminPermission.REVIEW);

        mockMvc.perform(viewUrl(12).cookie(sessionCookie(), csrfCookie()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(accessLogRepository, storage, fileRepository);
    }

    @Test
    void B6_지정되지_않은_REVIEW_관리자는_403이고_거부_기록이_1행_남는다() throws Exception {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(8L));
        admin(8L, AdminPermission.REVIEW);

        mockMvc.perform(authorized(viewUrl(12)).with(remoteAddr("203.0.113.8")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RESIDENCE_EVIDENCE_REVIEWER_REQUIRED"));

        ResidenceEvidenceAccessLog log = savedLog();
        assertThat(log.getAction()).isEqualTo(ResidenceEvidenceAccessAction.EVIDENCE_VIEW_DENIED);
        assertThat(log.getAdminAccountId()).isEqualTo(8L);
        assertThat(log.getLoginId()).isEqualTo("admin");
        assertThat(log.getEvidenceFileId()).isEqualTo(12L);
        assertThat(log.getIpAddress()).isEqualTo("203.0.113.8");
        verifyNoInteractions(storage, fileRepository);
    }

    @Test
    void B7_지정_관리자는_5분_이하_URL을_no_store로_받고_열람_기록이_1행_남는다() throws Exception {
        admin(7L, AdminPermission.REVIEW);
        when(fileRepository.findById(12L)).thenReturn(Optional.of(stored(12L, null)));
        when(storage.viewUrl(OBJECT_KEY)).thenReturn(new ViewUrl(VIEW_URL, NOW.plusSeconds(300)));

        mockMvc.perform(authorized(viewUrl(12)).with(remoteAddr("203.0.113.7")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("RESIDENCE_EVIDENCE_VIEW_URL_ISSUED"))
                .andExpect(jsonPath("$.message").value("증빙 열람 주소를 발급했습니다."))
                .andExpect(jsonPath("$.data.fileId").value(12))
                .andExpect(jsonPath("$.data.viewUrl").value(VIEW_URL))
                .andExpect(jsonPath("$.data.expiresAt").value("2026-10-30T04:05:00Z"));

        ResidenceEvidenceAccessLog log = savedLog();
        assertThat(log.getAction()).isEqualTo(ResidenceEvidenceAccessAction.EVIDENCE_VIEWED);
        assertThat(log.getAdminAccountId()).isEqualTo(7L);
        assertThat(log.getEvidenceFileId()).isEqualTo(12L);
        assertThat(log.getIpAddress()).isEqualTo("203.0.113.7");
    }

    @Test
    void B8_없거나_미확인_파기됨_파기_시각_지남이면_404이고_게이트웨이를_부르지_않는다() throws Exception {
        admin(7L, AdminPermission.REVIEW);
        when(fileRepository.findById(1L)).thenReturn(Optional.empty());
        when(fileRepository.findById(2L)).thenReturn(Optional.of(pending(2L)));
        ResidenceEvidenceFile destroyed = stored(3L, NOW.minusSeconds(60));
        destroyed.markDestroyed(NOW.minusSeconds(30));
        when(fileRepository.findById(3L)).thenReturn(Optional.of(destroyed));
        when(fileRepository.findById(4L)).thenReturn(Optional.of(stored(4L, NOW)));

        for (long fileId = 1; fileId <= 4; fileId++) {
            mockMvc.perform(authorized(viewUrl(fileId)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESIDENCE_EVIDENCE_NOT_FOUND"));
        }
        verifyNoInteractions(storage, accessLogRepository);
    }

    @Test
    void B9_게이트웨이_응답_위반이면_503이고_열람_기록이_없다() throws Exception {
        admin(7L, AdminPermission.REVIEW);
        when(fileRepository.findById(12L)).thenReturn(Optional.of(stored(12L, NOW.plusSeconds(3600))));
        when(storage.viewUrl(OBJECT_KEY)).thenThrow(new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE));

        mockMvc.perform(authorized(viewUrl(12)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("RESIDENCE_EVIDENCE_UNAVAILABLE"));
        verify(accessLogRepository, never()).save(any());
    }

    @Test
    void 열람_기록_저장이_실패하면_500이고_URL을_돌려주지_않는다() throws Exception {
        admin(7L, AdminPermission.REVIEW);
        when(fileRepository.findById(12L)).thenReturn(Optional.of(stored(12L, null)));
        when(storage.viewUrl(OBJECT_KEY)).thenReturn(new ViewUrl(VIEW_URL, NOW.plusSeconds(300)));
        when(accessLogRepository.save(any())).thenThrow(new IllegalStateException("audit down"));

        mockMvc.perform(authorized(viewUrl(12)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain("fake-sig"));
    }

    @Test
    void fileId가_1_미만이면_400이다() throws Exception {
        admin(7L, AdminPermission.REVIEW);

        mockMvc.perform(authorized(post("/api/v1/admin/review/residence-evidence-files/0/view-url")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(accessLogRepository, storage, fileRepository);
    }

    @Test
    void 회원_미디어_API는_증빙_용도를_받지_않는다() throws Exception {
        when(jwtTokenProvider.parseAccessToken("member-token")).thenReturn(30L);

        mockMvc.perform(post("/api/v1/media/presigned-urls")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer member-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fileUsage":"RESIDENCE_EVIDENCE","contentType":"image/png","sizeBytes":200000}
                                """))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(mediaService, storage);
        assertThat(EnumSet.allOf(FileUsage.class)).containsExactlyInAnyOrder(
                FileUsage.FIELD_PHOTO,
                FileUsage.STT_AUDIO,
                FileUsage.CHAT_IMAGE,
                FileUsage.POST_ATTACHMENT,
                // AI-019 팔방이 음성: 회원 업로드는 MediaMutationService.prepare에서 거절(GPU 워커 서버 경로만)
                FileUsage.TTS_AUDIO
        );
    }

    private ResidenceEvidenceAccessLog savedLog() {
        ArgumentCaptor<ResidenceEvidenceAccessLog> captor = ArgumentCaptor.forClass(ResidenceEvidenceAccessLog.class);
        verify(accessLogRepository).save(captor.capture());
        return captor.getValue();
    }

    private void admin(Long id, AdminPermission... permissions) {
        AdminAccount account = AdminAccount.create(
                "admin", "hash", "운영자", Set.copyOf(EnumSet.of(permissions[0], permissions)));
        ReflectionTestUtils.setField(account, "id", id);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(id)).thenReturn(Optional.of(account));
    }

    private static ResidenceEvidenceFile pending(Long id) {
        ResidenceEvidenceFile file = ResidenceEvidenceFile.reserve(
                30L,
                "residence-evidence/tmp/upload-" + id,
                "image/png",
                200_000,
                NOW.plus(10, ChronoUnit.MINUTES),
                NOW.plus(1, ChronoUnit.DAYS)
        );
        ReflectionTestUtils.setField(file, "id", id);
        return file;
    }

    private static ResidenceEvidenceFile stored(Long id, Instant destroyAfter) {
        ResidenceEvidenceFile file = pending(id);
        file.markStored(id == 12L ? OBJECT_KEY : "residence-evidence/final/object-" + id, "etag");
        if (destroyAfter != null) {
            ReflectionTestUtils.setField(file, "destroyAfter", destroyAfter);
        }
        return file;
    }

    private static MockHttpServletRequestBuilder viewUrl(long fileId) {
        return post("/api/v1/admin/review/residence-evidence-files/{fileId}/view-url", fileId);
    }

    private static MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
        return request.cookie(sessionCookie(), csrfCookie()).header("X-XSRF-TOKEN", CSRF);
    }

    private static RequestPostProcessor remoteAddr(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static Cookie sessionCookie() {
        return new Cookie(SESSION_COOKIE_NAME, SESSION);
    }

    private static Cookie csrfCookie() {
        return new Cookie("XSRF-TOKEN", CSRF);
    }
}
