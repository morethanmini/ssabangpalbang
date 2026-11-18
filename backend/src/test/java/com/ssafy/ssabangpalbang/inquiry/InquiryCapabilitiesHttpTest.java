package com.ssafy.ssabangpalbang.inquiry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest
@ContextConfiguration(classes = InquiryCapabilitiesHttpTest.TestApplication.class)
class InquiryCapabilitiesHttpTest {
    private static final String PATH = "/api/v1/advertising/inquiries/capabilities";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean JwtTokenProvider tokens;

    @Test
    void requiresAppBearerAuthentication() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).cookie(new Cookie("SSBP_ADMIN_SESSION", "synthetic-admin-session")))
                .andExpect(status().isUnauthorized());
    }

    @CsvSource({"invalid,UNAUTHORIZED", "expired,AUTH_ACCESS_TOKEN_EXPIRED"})
    @ParameterizedTest
    void rejectsInvalidOrExpiredBearer(String token, ErrorCode error) throws Exception {
        when(tokens.parseAccessToken(token)).thenThrow(new BusinessException(error));
        mvc.perform(get(PATH).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedCapabilityReadCannotEnableIntakeDeliveryOrBilling() throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        String body = mvc.perform(get(PATH).header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("INQUIRY_CAPABILITIES_SUCCESS"))
                .andExpect(jsonPath("$.data.availability").value("DISABLED"))
                .andExpect(jsonPath("$.data.intakeEnabled").value(false))
                .andExpect(jsonPath("$.data.deliveryEnabled").value(false))
                .andExpect(jsonPath("$.data.billingEnabled").value(false))
                .andExpect(jsonPath("$.data.deliveryMode").value("ADMIN_MANUAL"))
                .andExpect(jsonPath("$.data.contactCheckMode").value("ADMIN_REACHABILITY_CHECK"))
                .andExpect(jsonPath("$.data.unprocessedMaxDays").value(30))
                .andExpect(jsonPath("$.data.blockedReasons").value(contains(
                        "DATA_LIFECYCLE_CONTRACT_PENDING", "OPERATOR_RELEASE_REQUIRED")))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(body).path("data").size()).isEqualTo(8);
    }

    @ValueSource(strings = {"enabled", "businessId", "preview", "unknown"})
    @ParameterizedTest
    void rejectsAllQueryParametersWithoutReflectingTheirValues(String name) throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        String untrusted = "synthetic-untrusted-query-value";
        String body = mvc.perform(get(PATH).header("Authorization", "Bearer valid").queryParam(name, untrusted))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(untrusted);
    }

    @Test
    void rejectsRepeatedAndEmptyQueryValues() throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        mvc.perform(get(PATH).header("Authorization", "Bearer valid").queryParam("enabled", "true", "false"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(PATH).header("Authorization", "Bearer valid").queryParam("enabled", ""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void doesNotRegisterAnIntakePostHandler() throws Exception {
        when(tokens.parseAccessToken("valid")).thenReturn(7L);
        mvc.perform(post(PATH).header("Authorization", "Bearer valid")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"synthetic\":true}"))
                .andExpect(status().isMethodNotAllowed());
    }

    @Configuration(proxyBeanMethods = false)
    @Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class,
            com.ssafy.ssabangpalbang.inquiry.controller.InquiryCapabilitiesController.class,
            com.ssafy.ssabangpalbang.inquiry.service.InquiryCapabilitiesService.class,
            com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy.Registration.class})
    static class TestApplication {}
}
