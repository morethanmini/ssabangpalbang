package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentState;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.InboxItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Member;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Report;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.TargetDetail;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.ContentQuery;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService.InboxFilter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BE-021 관리자 신고함·콘텐츠 조회: 권한 경로 규칙, 앱 토큰 차단, 권한 회수, 입력 검증. */
@WebMvcTest(controllers = AdminModerationController.class)
@Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, GlobalExceptionHandler.class})
class AdminModerationControllerTest {

    private static final String SESSION = "session-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminModerationQueryService service;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AdminSessionStore sessionStore;

    @MockitoBean
    private AdminAccountRepository adminAccountRepository;

    @BeforeEach
    void loginAs() {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(7L));
    }

    private void admin(AdminPermission... permissions) {
        AdminAccount account = AdminAccount.create(
                "moderator", "hash", "운영자", Set.copyOf(EnumSet.of(permissions[0], permissions)));
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(7L)).thenReturn(Optional.of(account));
    }

    private static Cookie cookie() {
        return new Cookie(SESSION_COOKIE_NAME, SESSION);
    }

    private void emptyInbox() {
        when(service.inbox(any(), any(), anyInt(), anyInt()))
                .thenReturn(new PageResponse<>(List.of(), 0, 0, 20, 0));
    }

    @Test
    void 세션이_없거나_앱_토큰만_있으면_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/community/reports")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/community/reports")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void 신고함은_경로마다_그_권한이_있어야_한다() throws Exception {
        admin(AdminPermission.COMMUNITY);
        emptyInbox();

        mockMvc.perform(get("/api/v1/admin/community/reports").cookie(cookie())).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/review/reports").cookie(cookie())).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/ai-ops/reports").cookie(cookie())).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/review/apartment-reviews").cookie(cookie()))
                .andExpect(status().isForbidden());

        verify(service).inbox(eq(AdminPermission.COMMUNITY), any(), eq(0), eq(20));
    }

    @Test
    void REVIEW_관리자는_리뷰_신고함만_보고_커뮤니티_검색은_403이다() throws Exception {
        admin(AdminPermission.REVIEW);
        emptyInbox();

        mockMvc.perform(get("/api/v1/admin/review/reports").cookie(cookie())).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/community/posts").cookie(cookie())).andExpect(status().isForbidden());

        verify(service).inbox(eq(AdminPermission.REVIEW), any(), eq(0), eq(20));
    }

    @Test
    void BM_관리자만_BM_신고함을_보고_앱_토큰은_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/bm/reports")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token"))
                .andExpect(status().isUnauthorized());
        admin(AdminPermission.COMMUNITY);
        emptyInbox();
        mockMvc.perform(get("/api/v1/admin/bm/reports").cookie(cookie())).andExpect(status().isForbidden());

        admin(AdminPermission.BM);
        mockMvc.perform(get("/api/v1/admin/bm/reports").cookie(cookie())).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/community/reports").cookie(cookie())).andExpect(status().isForbidden());

        verify(service).inbox(eq(AdminPermission.BM), any(), eq(0), eq(20));
    }

    @Test
    void 권한을_회수하면_다음_요청부터_403이다() throws Exception {
        admin(AdminPermission.AI_OPS);
        emptyInbox();
        mockMvc.perform(get("/api/v1/admin/ai-ops/reports").cookie(cookie())).andExpect(status().isOk());

        admin(AdminPermission.BM);
        mockMvc.perform(get("/api/v1/admin/ai-ops/reports").cookie(cookie())).andExpect(status().isForbidden());
    }

    @Test
    void 신고함_필터를_서비스에_그대로_넘기고_status는_여러_번_받는다() throws Exception {
        admin(AdminPermission.COMMUNITY);
        Instant reportedAt = Instant.parse("2026-10-29T01:00:00Z");
        when(service.inbox(any(), any(), anyInt(), anyInt())).thenReturn(new PageResponse<>(List.of(
                new InboxItem(ContentReportTargetType.POST, 3L, new Member(5L, "작성자"), 2, 1,
                        Map.of(ContentReportReason.ABUSE, 2L), reportedAt, reportedAt)), 1, 1, 10, 1));

        mockMvc.perform(get("/api/v1/admin/community/reports").cookie(cookie())
                        .param("status", "RECEIVED", "IN_REVIEW")
                        .param("targetType", "POST")
                        .param("reason", "ABUSE")
                        .param("source", "MEMBER")
                        .param("ownerId", "5")
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_REPORT_INBOX_SUCCESS"))
                .andExpect(jsonPath("$.data.content[0].targetType").value("POST"))
                .andExpect(jsonPath("$.data.content[0].owner.nickname").value("작성자"))
                .andExpect(jsonPath("$.data.content[0].owner.email").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].reasonCounts.ABUSE").value(2));

        verify(service).inbox(AdminPermission.COMMUNITY, new InboxFilter(
                List.of(ContentReportStatus.RECEIVED, ContentReportStatus.IN_REVIEW),
                ContentReportTargetType.POST, ContentReportReason.ABUSE, "MEMBER", 5L, null, null), 1, 10);
    }

    @Test
    void 잘못된_대상_유형_쪽_크기_키워드_길이는_400이다() throws Exception {
        admin(AdminPermission.COMMUNITY);

        mockMvc.perform(get("/api/v1/admin/community/reports").cookie(cookie()).param("targetType", "MEMBER"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/community/reports").cookie(cookie()).param("size", "101"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/community/reports/targets/POST/0").cookie(cookie()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/community/posts").cookie(cookie()).param("keyword", "가".repeat(101)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 신고_대상_상세는_관리자와_접속_IP를_넘기고_스냅샷을_돌려준다() throws Exception {
        admin(AdminPermission.COMMUNITY);
        Instant at = Instant.parse("2026-10-29T01:00:00Z");
        when(service.targetDetail(any(), any(), any(), any(), any())).thenReturn(new TargetDetail(
                ContentReportTargetType.CHAT_MESSAGE, 9L, new Member(5L, "작성자"), null,
                List.of(new Report(1L, "MEMBER", new Member(3L, "신고자"), ContentReportReason.PRIVACY,
                        "설명", "채팅 스냅샷", null, ContentReportStatus.RECEIVED, at, at))));

        mockMvc.perform(get("/api/v1/admin/community/reports/targets/CHAT_MESSAGE/9").cookie(cookie())
                        .header("X-Real-IP", "10.0.0.1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_REPORT_TARGET_GET_SUCCESS"))
                .andExpect(jsonPath("$.data.content").doesNotExist())
                .andExpect(jsonPath("$.data.reports[0].snapshot").value("채팅 스냅샷"));

        verify(service).targetDetail(
                new AdminPrincipal(7L, "moderator", "운영자", Set.of(AdminPermission.COMMUNITY)),
                "10.0.0.1", AdminPermission.COMMUNITY, ContentReportTargetType.CHAT_MESSAGE, 9L);
    }

    @Test
    void 콘텐츠_검색과_상세는_경로에_맞는_유형과_오류_코드를_쓴다() throws Exception {
        admin(AdminPermission.COMMUNITY, AdminPermission.REVIEW);
        when(service.search(any(), any(), anyInt(), anyInt())).thenReturn(new PageResponse<>(List.of(), 0, 0, 20, 0));

        mockMvc.perform(get("/api/v1/admin/community/posts").cookie(cookie())
                        .param("keyword", "욕설").param("authorId", "5").param("boardType", "FREE")
                        .param("state", "HIDDEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_CONTENT_LIST_SUCCESS"));
        mockMvc.perform(get("/api/v1/admin/community/comments").cookie(cookie()).param("postId", "3"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/review/apartment-reviews").cookie(cookie())
                        .param("apartmentId", "8").param("memberId", "5"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/review/apartment-reviews/4").cookie(cookie()));

        verify(service).search(ContentReportTargetType.POST,
                new ContentQuery("욕설", 5L, null, "FREE", ContentState.HIDDEN), 0, 20);
        verify(service).search(ContentReportTargetType.COMMENT, new ContentQuery(null, null, 3L, null, null), 0, 20);
        verify(service).search(ContentReportTargetType.APARTMENT_REVIEW,
                new ContentQuery(null, 5L, 8L, null, null), 0, 20);
        verify(service).contentDetail(ContentReportTargetType.APARTMENT_REVIEW, 4L, ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void 조회_API만_있고_아파트_리뷰를_고치는_입력은_없다() {
        List<Method> handlers = Arrays.stream(AdminModerationController.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .toList();

        assertThat(handlers).isNotEmpty().allMatch(method -> method.isAnnotationPresent(GetMapping.class));
    }
}
