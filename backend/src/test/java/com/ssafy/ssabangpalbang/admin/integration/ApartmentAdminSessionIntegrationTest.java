package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.controller.AdminAuthController;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminLoginFailureStore;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.admin.service.AdminAuthService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminMatchRuleController;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminMatchRuleService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapController;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapQueryService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionRecollectService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationQueryService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.MatchRuleRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleApplyResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ReprocessSummary;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 아파트·실거래 API(S15P31F104-207 대표 경로)를 실제 BE-071 로그인 흐름으로 호출한다. 로그인 → 세션 쿠키 → XSRF 쿠키를
 * 헤더로 되돌려 보내기 → APARTMENT 권한 경로 허용, 컨트롤러가 받는 행위자는 그 관리자 계정 id다. BM 권한만 있는 관리자는 403,
 * 앱 토큰은 401, XSRF 없는 변경은 403. 관리자 계정은 H2, Redis는 전송만 메모리로 바꾼다. 서비스는 mock이다.
 */
@SpringBootTest(
        classes = ApartmentAdminSessionIntegrationTest.TestApplication.class,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:apartment_admin_session;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.flyway.enabled=false"
        }
)
@ActiveProfiles("apartment-admin-integration-test")
@AutoConfigureMockMvc
class ApartmentAdminSessionIntegrationTest {

    private static final String PASSWORD = "isolated-test-password";
    private static final String MATCH_RULES = "/api/v1/admin/apartment/match-rules";
    private static final String GAP_GROUPS = "/api/v1/admin/apartment/transaction-gaps/groups";
    private static final String BODY = "{\"aptSeq\": \"11680-4220\", \"aptDong\": \"101\", \"apartmentId\": 3382}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private AdminAccountRepository accounts;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    private MutableClock clock;

    @MockitoBean
    private StringRedisTemplate redis;

    @MockitoBean
    private JwtTokenProvider appTokens;

    @MockitoBean
    private AdminMatchRuleService matchRuleService;

    @MockitoBean
    private AdminTransactionGapQueryService gapQueryService;

    @MockitoBean
    private AdminTransactionRecollectService recollectService;

    @MockitoBean
    private GapRecommendationQueryService recommendationQueryService;

    @MockitoBean
    private AptSeqGeocodeService geocodeService;

    @BeforeEach
    void setupRedisIoOnly() {
        clock.reset();
        new InMemoryRedisFixture(redis, clock).install();
    }

    @Test
    void APARTMENT_관리자는_실제_세션과_XSRF로_변경하고_행위자는_관리자_계정_id다() throws Exception {
        AdminAccount account = newAccount(AdminPermission.APARTMENT);
        Cookies cookies = login(account.getLoginId());
        when(matchRuleService.apply(any(MatchRuleRequest.class), eq(account.getId())))
                .thenReturn(new MatchRuleApplyResponse(17L, true, ReprocessSummary.notRun()));

        mvc.perform(post(MATCH_RULES).secure(true)
                        .cookie(cookies.session(), cookies.csrf())
                        .header("X-XSRF-TOKEN", cookies.csrf().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ruleId").value(17));
        mvc.perform(get(GAP_GROUPS).secure(true).cookie(cookies.session()))
                .andExpect(status().isOk());

        verify(matchRuleService).apply(eq(new MatchRuleRequest("11680-4220", "101", 3382L)), eq(account.getId()));
    }

    @Test
    void XSRF_없는_변경과_BM_권한만_있는_관리자와_앱_토큰은_막힌다() throws Exception {
        Cookies apartment = login(newAccount(AdminPermission.APARTMENT).getLoginId());
        mvc.perform(post(MATCH_RULES).secure(true).cookie(apartment.session())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());

        Cookies bm = login(newAccount(AdminPermission.BM).getLoginId());
        mvc.perform(get(GAP_GROUPS).secure(true).cookie(bm.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mvc.perform(post(MATCH_RULES).secure(true)
                        .cookie(bm.session(), bm.csrf())
                        .header("X-XSRF-TOKEN", bm.csrf().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());

        mvc.perform(get(GAP_GROUPS).header(HttpHeaders.AUTHORIZATION, "Bearer app-token"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(matchRuleService, gapQueryService, appTokens);
    }

    private AdminAccount newAccount(AdminPermission permission) {
        return accounts.saveAndFlush(AdminAccount.create(
                "test-" + UUID.randomUUID(), passwords.encode(PASSWORD), "가상 관리자", Set.of(permission)
        ));
    }

    private record Cookies(Cookie session, Cookie csrf) {
    }

    private Cookies login(String loginId) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").secure(true)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.createObjectNode().put("loginId", loginId).put("password", PASSWORD).toString()))
                .andExpect(status().isOk())
                .andReturn();
        Cookie session = result.getResponse().getCookie("SSBP_ADMIN_SESSION");
        assertThat(session).isNotNull();
        MvcResult me = mvc.perform(get("/api/v1/admin/auth/me").secure(true).cookie(session))
                .andExpect(status().isOk())
                .andReturn();
        Cookie csrf = me.getResponse().getCookie("XSRF-TOKEN");
        if (csrf == null) {
            csrf = result.getResponse().getCookie("XSRF-TOKEN");
        }
        assertThat(csrf).isNotNull();
        return new Cookies(session, csrf);
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("apartment-admin-integration-test")
    @EnableAutoConfiguration
    @EntityScan({"com.ssafy.ssabangpalbang.admin.domain", "com.ssafy.ssabangpalbang.member"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.admin.repository", "com.ssafy.ssabangpalbang.member.repository"})
    @Import({
            AdminAuthController.class, AdminAuthService.class, AdminSessionStore.class, AdminLoginFailureStore.class,
            AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, GlobalExceptionHandler.class,
            AdminMatchRuleController.class, AdminTransactionGapController.class
    })
    static class TestApplication {

        @Bean
        MutableClock clock() {
            return new MutableClock();
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder();
        }
    }
}
