package com.ssafy.ssabangpalbang.loan.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.loan.dto.PolicyLoanCheckRequest;
import com.ssafy.ssabangpalbang.loan.service.PolicyLoanCheckService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PolicyLoanCheckController.class, properties = "loan.policy-loan-api.enabled=true")
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class, PolicyLoanCheckService.class,
        PolicyLoanCheckControllerTest.FixedClock.class})
class PolicyLoanCheckControllerTest {

    private static final String URI = "/api/v1/loan/policy-loan-checks";

    @TestConfiguration
    static class FixedClock {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-11-09T03:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void login() {
        when(jwtTokenProvider.parseAccessToken("tok")).thenReturn(7L);
    }

    private MockHttpServletRequestBuilder call(String body) {
        return post(URI).header("Authorization", "Bearer tok")
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static final String ELIGIBLE = "{\"purpose\":\"OWNER_OCCUPANCY\",\"age\":35,\"householder\":true,"
            + "\"singleHousehold\":false,\"newlywed\":false,\"firstTimeBuyer\":false,\"minorChildren\":0,"
            + "\"householdIncomeWon\":50000000,\"netAssetWon\":300000000,\"ownedHomeCount\":0,"
            + "\"housePriceWon\":400000000,\"exclusiveAreaM2\":59.9,\"regionType\":\"METROPOLITAN\","
            + "\"contractDate\":\"2026-10-01\"}";

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(post(URI).contentType(MediaType.APPLICATION_JSON).content(ELIGIBLE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 정상_요청은_상품별_결과와_기준일_출처_기관_심사_안내를_돌려준다() throws Exception {
        mockMvc.perform(call(ELIGIBLE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("POLICY_LOAN_CHECK_SUCCESS"))
                .andExpect(jsonPath("$.data.evaluatedOn").value("2026-11-09"))
                .andExpect(jsonPath("$.data.products.length()").value(2))
                .andExpect(jsonPath("$.data.products[0].productKey").value("BOGEUMJARI"))
                .andExpect(jsonPath("$.data.products[0].verdict").value("REFERENCE_POSSIBLE"))
                .andExpect(jsonPath("$.data.products[0].ruleBasisDate").value("2026-11-09"))
                .andExpect(jsonPath("$.data.products[0].officialUrl").value("https://www.hf.go.kr/ko/sub01/sub01_01_01.do"))
                .andExpect(jsonPath("$.data.products[0].ruleStale").value(false))
                .andExpect(jsonPath("$.data.products[1].productKey").value("DIDIMDOL"))
                .andExpect(jsonPath("$.data.products[1].limitGuide.ruleVersion").value("didimdol-limit-from-20250628"))
                .andExpect(jsonPath("$.data.products[1].limitGuide.maxAmountWon").value(200000000))
                .andExpect(jsonPath("$.data.products[1].finalReviewNotice").isNotEmpty())
                .andExpect(jsonPath("$.data.notices.approvalNotGuaranteed").value(true))
                .andExpect(jsonPath("$.data.notices.notRecommendationRanking").value(true));
    }

    @Test
    void 빈_요청도_받고_적격_판정_없이_추가_확인_필요를_돌려준다() throws Exception {
        mockMvc.perform(call("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.products[0].verdict").value("NEEDS_CHECK"))
                .andExpect(jsonPath("$.data.products[1].verdict").value("NEEDS_CHECK"))
                .andExpect(jsonPath("$.data.products[1].limitGuide.reason").value("CONTRACT_DATE_REQUIRED"));
    }

    @Test
    void 응답에_입력_금액을_되돌려주지_않는다() throws Exception {
        String body = mockMvc.perform(call(ELIGIBLE)).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("50000000").doesNotContain("300000000");
    }

    @Test
    void 범위를_벗어나거나_형식이_틀린_입력은_400이다() throws Exception {
        String[] bad = {
                "{\"age\":-1}",
                "{\"age\":151}",
                "{\"householdIncomeWon\":-1}",
                "{\"minorChildren\":31}",
                "{\"exclusiveAreaM2\":59.123}",
                "{\"purpose\":\"SPECULATION\"}",
                "{\"contractDate\":\"2026-13-01\"}",
        };
        for (String body : bad) {
            mockMvc.perform(call(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        }
    }

    @Test
    void 정수_항목에_소수나_문자열이_오면_잘라_받지_않고_400이다() throws Exception {
        String[] bad = {
                "{\"age\":35.9}",
                "{\"age\":\"35\"}",
                "{\"minorChildren\":1.5}",
                "{\"ownedHomeCount\":0.5}",
                "{\"householdIncomeWon\":50000000.5}",
                "{\"housePriceWon\":\"400000000\"}",
                "{\"age\":3000000000}",
        };
        for (String body : bad) {
            mockMvc.perform(call(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        }
        mockMvc.perform(call("{\"age\":35,\"householdIncomeWon\":50000000,\"minorChildren\":null}"))
                .andExpect(status().isOk());
    }

    @Test
    void 요청_문자열은_입력_값을_노출하지_않는다() {
        PolicyLoanCheckRequest request = new PolicyLoanCheckRequest(null, 35, true, false, false, false, 0,
                50_000_000L, null, 300_000_000L, 0, 400_000_000L, null, null, null);
        assertThat(request.toString()).isEqualTo("PolicyLoanCheckRequest[redacted]");
    }

    @Test
    void 기능_플래그가_꺼져_있으면_빈이_만들어지지_않아_경로가_없다() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of())
                .withUserConfiguration(PolicyLoanCheckController.class)
                .withBean(PolicyLoanCheckService.class, () -> new PolicyLoanCheckService(Clock.systemUTC(), 90))
                .run(context -> assertThat(context).doesNotHaveBean(PolicyLoanCheckController.class));
        new ApplicationContextRunner()
                .withUserConfiguration(PolicyLoanCheckController.class)
                .withBean(PolicyLoanCheckService.class, () -> new PolicyLoanCheckService(Clock.systemUTC(), 90))
                .withPropertyValues("loan.policy-loan-api.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(PolicyLoanCheckController.class));
    }
}
