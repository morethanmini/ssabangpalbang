package com.ssafy.ssabangpalbang.identityverification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationAttempt;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest
@ContextConfiguration(classes = IdentityVerificationCapabilitiesHttpTest.TestApplication.class)
class IdentityVerificationCapabilitiesHttpTest {
    private static final String PATH = "/api/v1/identity-verifications/capabilities";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ApplicationContext context;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;
    @MockitoBean JwtTokenProvider tokens;

    @Test
    void requiresAppTokenAndDoesNotAcceptAdminCookieAsIdentity() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).cookie(new Cookie("SSBP_ADMIN_SESSION", "synthetic-admin-session")))
                .andExpect(status().isUnauthorized());
    }

    @CsvSource({"invalid,UNAUTHORIZED", "expired,AUTH_ACCESS_TOKEN_EXPIRED"})
    @ParameterizedTest
    void rejectsInvalidOrExpiredAppToken(String token, ErrorCode code) throws Exception {
        when(tokens.parseAccessToken(token)).thenThrow(new BusinessException(code));
        mvc.perform(get(PATH).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedReadNeverAdvertisesLiveIdentityOrResidencyVerification() throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        String body = mvc.perform(get(PATH).header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS"))
                .andExpect(jsonPath("$.data.availability").value("DISABLED"))
                .andExpect(jsonPath("$.data.verificationEnabled").value(false))
                .andExpect(jsonPath("$.data.residencyVerificationEnabled").value(false))
                .andExpect(jsonPath("$.data.blockedReasons").value(contains(
                        "PROVIDER_NOT_CONFIGURED", "LIVE_VERIFICATION_NOT_IMPLEMENTED", "RESIDENCY_VERIFICATION_NOT_RELEASED")))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(body).path("data").size()).isEqualTo(4);
    }

    @ValueSource(strings = {"enabled", "verified", "provider", "memberId", "unknown"})
    @ParameterizedTest
    void rejectsQueryOverridesWithoutReflectingInput(String name) throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        String untrusted = "synthetic-untrusted-value";
        String body = mvc.perform(get(PATH).header("Authorization", "Bearer valid").queryParam(name, untrusted))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(untrusted);
    }

    @Test
    void rejectsEmptyOrRepeatedOverrides() throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        mvc.perform(get(PATH).header("Authorization", "Bearer valid").queryParam("enabled", ""))
                .andExpect(status().isBadRequest());
        mvc.perform(get(PATH).header("Authorization", "Bearer valid").queryParam("enabled", "true", "false"))
                .andExpect(status().isBadRequest());
    }

    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    @ParameterizedTest
    void writeRequestsCannotTurnCapabilitiesIntoVerification(String method) throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        mvc.perform(request(HttpMethod.valueOf(method), PATH).header("Authorization", "Bearer valid")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"verified\":true}"))
                .andExpect(status().isMethodNotAllowed());
    }

    @ValueSource(strings = {"", "/start", "/complete", "/callback", "/mock-success"})
    @ParameterizedTest
    void doesNotExposeStartCompletionCallbackOrMockSuccess(String suffix) throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        mvc.perform(post("/api/v1/identity-verifications" + suffix).header("Authorization", "Bearer valid")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"verified\":true}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void featureRegistersOnlyReadCapabilityAndNoProviderOrAttemptBeans() {
        var owned = mappings.getHandlerMethods().entrySet().stream()
                .filter(entry -> entry.getValue().getBeanType().getPackageName()
                        .startsWith("com.ssafy.ssabangpalbang.identityverification"))
                .toList();
        assertThat(owned).hasSize(1);
        assertThat(owned.get(0).getKey().getPatternValues()).containsExactly(PATH);
        assertThat(owned.get(0).getKey().getMethodsCondition().getMethods()).containsExactly(RequestMethod.GET);
        assertThat(context.getBeanNamesForType(IdentityVerificationProvider.class)).isEmpty();
        assertThat(context.getBeanNamesForType(IdentityVerificationAttempt.class)).isEmpty();
    }

    @Configuration(proxyBeanMethods = false)
    @Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
    // 같은 패키지 Postgres 테스트의 @TestConfiguration까지 스캔하면 Testcontainers가 떠서 Docker 없는 CI에서 깨진다.
    @ComponentScan(
            basePackages = "com.ssafy.ssabangpalbang.identityverification",
            excludeFilters = @ComponentScan.Filter(TestConfiguration.class)
    )
    static class TestApplication {}
}
