package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.RunItem;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.RunPage;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ADMIN-002 B1 — 관리자 AI 실행 조회 API: 권한 경로 규칙·입력 검증·응답 모양(회원 ID 없음). */
@WebMvcTest(AiExecutionAdminController.class)
@Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, GlobalExceptionHandler.class})
class AiExecutionAdminControllerTest {

    private static final String SESSION = "session-token";
    private static final String BASE = "/api/v1/admin/ai-ops/executions";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AiExecutionAdminQueryService service;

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
                "admin", "hash", "운영자", Set.copyOf(EnumSet.of(permissions[0], permissions)));
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(7L)).thenReturn(Optional.of(account));
    }

    private static Cookie cookie() {
        return new Cookie(SESSION_COOKIE_NAME, SESSION);
    }

    @Test
    void 세션이_없으면_401이고_서비스는_호출되지_않는다() throws Exception {
        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void AI_OPS_권한이_없는_관리자는_403이다() throws Exception {
        admin(AdminPermission.BM);

        mockMvc.perform(get(BASE).cookie(cookie())).andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/summary").cookie(cookie())).andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/1").cookie(cookie())).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void AI_OPS_관리자는_목록을_조회하고_응답에_회원_ID가_없다() throws Exception {
        admin(AdminPermission.AI_OPS);
        RunItem item = new RunItem(5L, "REPORT", "USER_REQUEST", "SUCCEEDED",
                AiExecutionQueryService.RecordState.COMPLETE, true, true, null, "NONE", null, null,
                1, 3L, 4L, 9L, Instant.parse("2026-10-26T01:00:00Z"),
                Instant.parse("2026-10-26T01:00:01Z"), Instant.parse("2026-10-26T01:00:03Z"), 2000L);
        when(service.list(any(), eq(null), eq(null))).thenReturn(new RunPage(List.of(item), null, false));

        mockMvc.perform(get(BASE).cookie(cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("AI_EXECUTION_LIST_SUCCESS"))
                .andExpect(jsonPath("$.data.content[0].runId").value(5))
                .andExpect(jsonPath("$.data.content[0].durationMs").value(2000))
                .andExpect(jsonPath("$.data.content[0].memberId").doesNotExist())
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    @Test
    void 잘못된_필터는_서비스가_400으로_거절한다() throws Exception {
        admin(AdminPermission.AI_OPS);
        when(service.list(any(), eq(null), eq(null)))
                .thenThrow(new BusinessException(ErrorCode.INVALID_INPUT_VALUE));

        mockMvc.perform(get(BASE).param("featureType", "BOGUS").cookie(cookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }

    @Test
    void 날짜_형식이_틀리거나_runId가_양수가_아니면_400이다() throws Exception {
        admin(AdminPermission.AI_OPS);

        mockMvc.perform(get(BASE).param("from", "어제").cookie(cookie()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(BASE + "/0").cookie(cookie()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 없는_실행은_404이다() throws Exception {
        admin(AdminPermission.AI_OPS);
        when(service.get(99L)).thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        mockMvc.perform(get(BASE + "/99").cookie(cookie()))
                .andExpect(status().isNotFound());
    }
}
