package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.DocumentType;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.Status;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.AdminDetail;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.ApplicationView;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BE-075 HTTP 경계: 앱 JWT만 신청, 관리자 경로는 세션·REVIEW·CSRF, 본문 검증. 상태기계는 PostgresTest가 본다. */
@WebMvcTest({ResidenceApplicationController.class, AdminResidenceApplicationController.class})
@Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, GlobalExceptionHandler.class})
class ResidenceApplicationHttpTest {

    static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000218");
    static final ApplicationView VIEW = new ApplicationView(ID, 3L, "거주단지", DocumentType.MAIL, Status.SUBMITTED, 1,
            null, null, null, Instant.parse("2026-11-07T01:00:00Z"), null, null, null, null, null);

    @Autowired MockMvc mvc;
    @MockitoBean ResidenceApplicationService service;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean AdminSessionStore sessions;
    @MockitoBean AdminAccountRepository admins;

    @BeforeEach
    void auth() {
        when(tokens.parseAccessToken("app")).thenReturn(7L);
    }

    @Test
    void 신청은_앱_JWT만_받고_파일은_1장에서_3장이다() throws Exception {
        String valid = """
                {"apartmentId":3,"documentType":"MAIL","evidenceFileIds":[11],
                 "identityVerificationRequestId":"00000000-0000-4000-8000-000000000001"}
                """;
        mvc.perform(post("/api/v1/residence-applications").contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isUnauthorized());
        for (String invalid : List.of(
                valid.replace("[11]", "[]"),
                valid.replace("[11]", "[1,2,3,4]"),
                valid.replace("\"MAIL\"", "\"SELFIE\""),
                "{\"apartmentId\":3,\"documentType\":\"MAIL\",\"evidenceFileIds\":[11]}")) {
            mvc.perform(post("/api/v1/residence-applications").header("Authorization", "Bearer app")
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);

        when(service.submit(eq(7L), any())).thenReturn(VIEW);
        mvc.perform(post("/api/v1/residence-applications").header("Authorization", "Bearer app")
                        .contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.applicationId").value(ID.toString()))
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
        mvc.perform(get("/api/v1/residence-applications/me").header("Authorization", "Bearer app"))
                .andExpect(status().isOk());
    }

    @Test
    void 심사는_관리자_세션_REVIEW_CSRF가_있어야_하고_응답은_저장하지_않는다() throws Exception {
        String path = "/api/v1/admin/review/residence-applications/" + ID + "/approve";
        String body = "{\"nameMatched\":true,\"addressMatched\":true,\"recentIssued\":true,\"issuerVerified\":true}";
        mvc.perform(post(path).header("Authorization", "Bearer app").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        session(AdminPermission.COMMUNITY);
        mvc.perform(post(path).cookie(new Cookie("SSBP_ADMIN_SESSION", "session"), new Cookie("XSRF-TOKEN", "csrf"))
                        .header("X-XSRF-TOKEN", "csrf").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        session(AdminPermission.REVIEW);
        mvc.perform(post(path).cookie(new Cookie("SSBP_ADMIN_SESSION", "session"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);

        when(service.approve(any(), eq(ID), any())).thenReturn(new AdminDetail(VIEW, 7L, "회원", true, "서울특별시 거주로 1",
                null, true, 7L, true, true, true, true, List.of(), List.of()));
        mvc.perform(post(path).cookie(new Cookie("SSBP_ADMIN_SESSION", "session"), new Cookie("XSRF-TOKEN", "csrf"))
                        .header("X-XSRF-TOKEN", "csrf").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.application.applicationId").value(ID.toString()));
        mvc.perform(get("/api/v1/admin/review/residence-applications").param("status", "APPROVED")
                        .cookie(new Cookie("SSBP_ADMIN_SESSION", "session")))
                .andExpect(status().isOk());
    }

    private void session(AdminPermission permission) {
        when(sessions.touch("session")).thenReturn(Optional.of(7L));
        AdminAccount account = AdminAccount.create("reviewer", "unused", "심사자", Set.of(permission));
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(admins.findById(7L)).thenReturn(Optional.of(account));
    }
}
