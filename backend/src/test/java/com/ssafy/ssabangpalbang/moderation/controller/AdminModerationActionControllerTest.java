package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationResult;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionReleaseRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberSanctionResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.ModerationDecisionResponse;
import com.ssafy.ssabangpalbang.moderation.service.MemberSanctionService;
import com.ssafy.ssabangpalbang.moderation.service.ModerationDecisionService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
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

/** BE-022 신고 판정·회원 제재 API의 권한 경로·세션·CSRF·입력 검증. 실제 관리자 보안 체인을 쓰고 서비스만 가짜로 둔다. */
@WebMvcTest(AdminModerationActionController.class)
@Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, GlobalExceptionHandler.class})
class AdminModerationActionControllerTest {

    static final String SESSION = "session-token";
    static final String CSRF = "csrf-token";
    static final String DECISION = "/api/v1/admin/community/reports/targets/POST/42/decision";
    static final String SANCTIONS = "/api/v1/admin/community/members/12/sanctions";
    static final String HIDE = """
            {"result": "ACTIONED", "contentAction": "HIDE", "reasonCode": "ABUSE", "publicReason": "비방"}
            """;
    static final String WARNING = """
            {"type": "WARNING", "reasonCode": "SPAM"}
            """;
    static final String RELEASE = SANCTIONS + "/3/release";
    static final String APPEAL = """
            {"reason": "재검토 결과 비방 아님", "appealAccepted": true}
            """;

    @Autowired MockMvc mockMvc;

    @MockitoBean JwtTokenProvider jwtTokenProvider;
    @MockitoBean AdminSessionStore sessionStore;
    @MockitoBean AdminAccountRepository adminAccountRepository;
    @MockitoBean ModerationDecisionService decisionService;
    @MockitoBean MemberSanctionService sanctionService;

    @BeforeEach
    void session() {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(7L));
    }

    @Test
    void 세션이_없거나_CSRF가_없으면_판정하지_않는다() throws Exception {
        mockMvc.perform(json(post(DECISION), HIDE).cookie(new Cookie("XSRF-TOKEN", CSRF)).header("X-XSRF-TOKEN", CSRF))
                .andExpect(status().isUnauthorized());

        admin(AdminPermission.COMMUNITY);
        mockMvc.perform(json(post(DECISION), HIDE).cookie(new Cookie(SESSION_COOKIE_NAME, SESSION)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(decisionService);
    }

    @Test
    void 판정은_신고함과_같은_권한_경로를_따른다() throws Exception {
        admin(AdminPermission.COMMUNITY);
        when(decisionService.decide(any(), any(), any(), any(), any())).thenReturn(new ModerationDecisionResponse(
                5L, ContentReportTargetType.POST, 42L, ModerationResult.ACTIONED, ModerationContentAction.HIDE, 2, Instant.now()));

        mockMvc.perform(authorized(json(post(DECISION), HIDE)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("ADMIN_REPORT_DECISION_SUCCESS"))
                .andExpect(jsonPath("$.data.closedReportCount").value(2));
        verify(decisionService).decide(any(), eq(AdminPermission.COMMUNITY), eq(ContentReportTargetType.POST), eq(42L), any());

        mockMvc.perform(authorized(json(post("/api/v1/admin/review/reports/targets/APARTMENT_REVIEW/3/decision"), HIDE)))
                .andExpect(status().isForbidden());
    }

    @Test
    void 판정_입력이_맞지_않으면_400이다() throws Exception {
        admin(AdminPermission.COMMUNITY);

        for (String body : List.of(
                """
                {"result": "DISMISSED", "contentAction": "HIDE"}
                """,
                """
                {"result": "ACTIONED", "contentAction": "DELETE"}
                """,
                """
                {"result": "ACTIONED", "contentAction": "HIDE", "reasonCode": "ABUSE", "publicReason": "%s"}
                """.formatted("가".repeat(201)),
                """
                {"result": "ACTIONED", "contentAction": "SUSPEND", "reasonCode": "ABUSE"}
                """
        )) {
            mockMvc.perform(authorized(json(post(DECISION), body))).andExpect(status().isBadRequest());
        }
        mockMvc.perform(authorized(json(post("/api/v1/admin/community/reports/targets/POST/0/decision"), HIDE)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(decisionService);
    }

    @Test
    void 제재는_COMMUNITY_권한만_부과하고_조회한다() throws Exception {
        admin(AdminPermission.REVIEW, AdminPermission.BM);
        mockMvc.perform(authorized(json(post(SANCTIONS), WARNING))).andExpect(status().isForbidden());
        mockMvc.perform(authorized(get(SANCTIONS))).andExpect(status().isForbidden());
        verifyNoInteractions(sanctionService);

        admin(AdminPermission.COMMUNITY);
        MemberSanctionResponse sanction = new MemberSanctionResponse(1L, 12L, MemberSanctionType.WARNING,
                ContentReportReason.SPAM, null, null, null, Instant.now(), null, false, "admin", null, null, "PM-009 v1",
                Instant.now());
        when(sanctionService.impose(any(), eq(12L), any())).thenReturn(sanction);
        when(sanctionService.list(12L)).thenReturn(List.of(sanction));

        mockMvc.perform(authorized(json(post(SANCTIONS), WARNING)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_MEMBER_SANCTION_CREATE_SUCCESS"))
                .andExpect(jsonPath("$.data.type").value("WARNING"));
        mockMvc.perform(authorized(get(SANCTIONS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_MEMBER_SANCTION_LIST_SUCCESS"))
                .andExpect(jsonPath("$.data[0].sanctionId").value(1));
    }

    @Test
    void 제재_입력이_맞지_않으면_400이다() throws Exception {
        admin(AdminPermission.COMMUNITY);

        for (String body : List.of(
                """
                {"reasonCode": "SPAM"}
                """,
                """
                {"type": "WARNING"}
                """,
                """
                {"type": "WARNING", "reasonCode": "SPAM", "decisionId": 0}
                """,
                """
                {"type": "BAN", "reasonCode": "SPAM"}
                """
        )) {
            mockMvc.perform(authorized(json(post(SANCTIONS), body))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(sanctionService);
    }

    @Test
    void 제재_해제는_COMMUNITY_권한과_CSRF가_있어야_하고_사유가_필요하다() throws Exception {
        admin(AdminPermission.REVIEW);
        mockMvc.perform(authorized(json(post(RELEASE), APPEAL))).andExpect(status().isForbidden());

        admin(AdminPermission.COMMUNITY);
        mockMvc.perform(json(post(RELEASE), APPEAL).cookie(new Cookie(SESSION_COOKIE_NAME, SESSION)))
                .andExpect(status().isForbidden());
        for (String body : List.of(
                "{}",
                """
                {"reason": "  ", "appealAccepted": true}
                """,
                """
                {"reason": "%s"}
                """.formatted("가".repeat(191))
        )) {
            mockMvc.perform(authorized(json(post(RELEASE), body))).andExpect(status().isBadRequest());
        }
        mockMvc.perform(authorized(json(post(SANCTIONS + "/0/release"), APPEAL))).andExpect(status().isBadRequest());
        verifyNoInteractions(sanctionService);

        when(sanctionService.release(any(), eq(12L), eq(3L), any())).thenReturn(new MemberSanctionResponse(3L, 12L,
                MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null, Instant.now(),
                Instant.now(), false, "admin", Instant.now(), "이의 인용: 재검토 결과 비방 아님", "PM-009 v1", Instant.now()));

        mockMvc.perform(authorized(json(post(RELEASE), APPEAL)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("ADMIN_MEMBER_SANCTION_RELEASE_SUCCESS"))
                .andExpect(jsonPath("$.data.releaseReason").value("이의 인용: 재검토 결과 비방 아님"));
        verify(sanctionService).release(any(), eq(12L), eq(3L),
                eq(new MemberSanctionReleaseRequest("재검토 결과 비방 아님", true)));
    }

    private void admin(AdminPermission first, AdminPermission... rest) {
        AdminAccount account = AdminAccount.create("admin", "hash", "운영자", Set.copyOf(EnumSet.of(first, rest)));
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(7L)).thenReturn(Optional.of(account));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie(SESSION_COOKIE_NAME, SESSION), new Cookie("XSRF-TOKEN", CSRF))
                .header("X-XSRF-TOKEN", CSRF);
    }
}
