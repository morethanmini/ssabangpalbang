package com.ssafy.ssabangpalbang.loan.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.loan.service.RepaymentEstimateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RepaymentEstimateController.class, properties = "loan.repayment-api.enabled=true")
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class, RepaymentEstimateService.class})
class RepaymentEstimateControllerTest {

    private static final String URI = "/api/v1/loan/repayment-estimates";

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

    private static String body(String method, String principal, String rate, String months) {
        return "{\"method\":" + method + ",\"principalWon\":" + principal
                + ",\"annualRatePercent\":" + rate + ",\"months\":" + months + "}";
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(post(URI).contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"EQUAL_PAYMENT\"", "100000000", "4", "360")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 정상_요청은_계산_결과와_한도_불가_안내를_돌려준다() throws Exception {
        mockMvc.perform(call(body("\"EQUAL_PAYMENT\"", "100000000", "4", "360")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPAYMENT_ESTIMATE_SUCCESS"))
                .andExpect(jsonPath("$.data.firstPaymentWon").value(477415))
                .andExpect(jsonPath("$.data.totalInterestWon").value(71869605))
                .andExpect(jsonPath("$.data.schedule").isEmpty())
                .andExpect(jsonPath("$.data.limit.available").value(false))
                .andExpect(jsonPath("$.data.limit.reason").value("LIMIT_RULES_NOT_VERIFIED"))
                .andExpect(jsonPath("$.data.notices.approvalNotGuaranteed").value(true));
    }

    @Test
    void includeSchedule이_true이면_회차표를_포함한다() throws Exception {
        mockMvc.perform(call("{\"method\":\"EQUAL_PRINCIPAL\",\"principalWon\":12000000,"
                        + "\"annualRatePercent\":0,\"months\":12,\"includeSchedule\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.schedule.length()").value(12))
                .andExpect(jsonPath("$.data.schedule[11].remainingBalanceWon").value(0));
    }

    @Test
    void 범위를_벗어나거나_빠진_입력은_400이다() throws Exception {
        String[] bad = {
                body("\"EQUAL_PAYMENT\"", "0", "4", "360"),
                body("\"EQUAL_PAYMENT\"", "-5", "4", "360"),
                body("\"EQUAL_PAYMENT\"", "10000000000001", "4", "360"),
                body("\"EQUAL_PAYMENT\"", "100000000", "-0.1", "360"),
                body("\"EQUAL_PAYMENT\"", "100000000", "100.1", "360"),
                body("\"EQUAL_PAYMENT\"", "100000000", "4.12345", "360"),
                body("\"EQUAL_PAYMENT\"", "100000000", "4", "0"),
                body("\"EQUAL_PAYMENT\"", "100000000", "4", "601"),
                body("\"BALLOON\"", "100000000", "4", "360"),
                "{\"principalWon\":100000000,\"annualRatePercent\":4,\"months\":360}",
                "{\"method\":\"EQUAL_PAYMENT\",\"annualRatePercent\":4,\"months\":360}",
                "{\"method\":\"EQUAL_PAYMENT\",\"principalWon\":\"abc\",\"annualRatePercent\":4,\"months\":360}",
        };
        for (String b : bad) {
            mockMvc.perform(call(b)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void 기능_플래그가_꺼져_있으면_빈이_만들어지지_않아_경로가_없다() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of())
                .withUserConfiguration(RepaymentEstimateController.class)
                .withBean(RepaymentEstimateService.class)
                .run(context -> assertThat(context).doesNotHaveBean(RepaymentEstimateController.class));
        new ApplicationContextRunner()
                .withUserConfiguration(RepaymentEstimateController.class)
                .withBean(RepaymentEstimateService.class)
                .withPropertyValues("loan.repayment-api.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(RepaymentEstimateController.class));
    }
}
