package com.ssafy.ssabangpalbang.chatbot.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageCreateResponse;
import com.ssafy.ssabangpalbang.chatbot.integration.ChatbotAnswerRequestedEvent;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageCreateResponse.BasisPolicyBody;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageCreateResponse.MessageBody;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageCreateResponse.PollingBody;
import com.ssafy.ssabangpalbang.chatbot.service.ChatbotAskService;
import com.ssafy.ssabangpalbang.chatbot.service.ChatbotMessageService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.service.LocationLedgerUnavailableException;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ChatbotMessageController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class
})
class ChatbotAskControllerTest {

    private static final String TOKEN = "access-token";
    private static final String URI =
            "/api/v1/apartments/15/chatbot/conversations/41/messages";
    private static final OffsetDateTime CREATED_AT =
            OffsetDateTime.parse("2026-07-25T16:10:00+09:00");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChatbotAskService askService;

    @MockitoBean
    private ChatbotMessageService messageService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private LocationUsageRecorder locationUsageRecorder;

    @BeforeEach
    void setUp() {
        when(jwtTokenProvider.parseAccessToken(TOKEN)).thenReturn(7L);
    }

    private MockHttpServletRequestBuilder ask(String body) {
        return post(URI)
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    @Test
    void w1_정상_요청은_202와_성공_코드를_반환한다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenReturn(response());

        mockMvc.perform(ask("{\"content\":\"교통 어때요?\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code")
                        .value("CHATBOT_MESSAGE_ACCEPTED"));
    }

    @Test
    void w2_응답은_정본의_필드를_모두_포함한다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenReturn(response());

        mockMvc.perform(ask("{\"content\":\"교통 어때요?\"}"))
                .andExpect(jsonPath("$.data.conversationId").value(41))
                .andExpect(jsonPath("$.data.basisPolicy.basisType")
                        .value("REPORT"))
                .andExpect(jsonPath("$.data.basisPolicy.reportId").value(48))
                .andExpect(jsonPath("$.data.userMessage.messageId").value(53))
                .andExpect(jsonPath("$.data.assistantMessage.status")
                        .value("PENDING"))
                .andExpect(jsonPath("$.data.polling.messageHistoryApi")
                        .exists())
                .andExpect(jsonPath("$.data.polling.recommendedIntervalMs")
                        .value(2500));
    }

    @Test
    void w3_assistantMessage의_content는_null이다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenReturn(response());

        mockMvc.perform(ask("{\"content\":\"교통 어때요?\"}"))
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .hasJsonPath())
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .isEmpty());
    }

    @Test
    void w4_빈_content는_400이다() throws Exception {
        mockMvc.perform(ask("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));

        verifyNoInteractions(askService);
    }

    @Test
    void w5_미인증_요청은_401이다() throws Exception {
        mockMvc.perform(post(URI)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"교통 어때요?\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code")
                        .value("AUTH_ACCESS_TOKEN_INVALID"));

        verifyNoInteractions(askService);
    }

    @Test
    void w6_이전_답변_진행_중이면_409다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenThrow(new BusinessException(
                        ErrorCode.CHATBOT_RESPONSE_IN_PROGRESS
                ));

        mockMvc.perform(ask("{\"content\":\"교통 어때요?\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("CHATBOT_RESPONSE_IN_PROGRESS"));
    }

    @Test
    void w7_응답에_retryable_필드가_없다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenReturn(response());

        mockMvc.perform(ask("{\"content\":\"교통 어때요?\"}"))
                .andExpect(jsonPath("$.data.userMessage.retryable")
                        .doesNotExist())
                .andExpect(jsonPath("$.data.assistantMessage.retryable")
                        .doesNotExist());
    }

    @Test
    void 대화가_없으면_404다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenThrow(new BusinessException(
                        ErrorCode.CHATBOT_CONVERSATION_NOT_FOUND
                ));

        mockMvc.perform(ask("{\"content\":\"교통 어때요?\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("CHATBOT_CONVERSATION_NOT_FOUND"));
    }

    @Test
    void 아파트_ID가_0이면_400이다() throws Exception {
        mockMvc.perform(post(
                        "/api/v1/apartments/0/chatbot/conversations/41/messages"
                )
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"교통 어때요?\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }

    private static String locationBody(String latitude, String longitude,
                                       String accuracy, String capturedAt) {
        return "{\"content\":\"근처 마트 알려줘\",\"location\":{"
                + "\"latitude\":" + latitude + ",\"longitude\":" + longitude
                + ",\"accuracy\":" + accuracy
                + ",\"capturedAt\":\"" + capturedAt + "\"}}";
    }

    @Test
    void l1_장소_질문의_유효한_위치는_기준_좌표로_넘기고_원장에_USED로_남긴다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), eq("근처 마트 알려줘"), any()))
                .thenReturn(response());

        mockMvc.perform(ask(locationBody(
                        "37.50123", "127.03912", "25.5",
                        OffsetDateTime.now().minusSeconds(30).toString())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code")
                        .value("CHATBOT_MESSAGE_ACCEPTED"));

        org.mockito.Mockito.verify(askService).ask(15L, 41L, 7L, "근처 마트 알려줘",
                new ChatbotAnswerRequestedEvent.SearchPoint(37.50123, 127.03912));
        // 장소 검색 기준 좌표로 쓰므로 USED로 남긴다(BE-002). 좌표는 원장에 넘기지 않는다.
        org.mockito.Mockito.verify(locationUsageRecorder).record(
                7L,
                LocationUsagePurpose.CHATBOT_LOCATION,
                LocationUsageOutcome.USED,
                null,
                null
        );
    }

    @Test
    void l1_장소_질문이_아니면_위치를_받기만_하고_RECEIVED_UNUSED로_남긴다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenReturn(response());

        mockMvc.perform(ask("{\"content\":\"관리비 어때?\",\"location\":{"
                        + "\"latitude\":37.50123,\"longitude\":127.03912,\"accuracy\":25.5,"
                        + "\"capturedAt\":\"" + OffsetDateTime.now().minusSeconds(30) + "\"}}"))
                .andExpect(status().isAccepted());

        org.mockito.Mockito.verify(locationUsageRecorder).record(
                7L,
                LocationUsagePurpose.CHATBOT_LOCATION,
                LocationUsageOutcome.RECEIVED_UNUSED,
                null,
                null
        );
    }

    @Test
    void l1_원장_기록이_실패해도_질문은_202로_처리한다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), eq("근처 마트 알려줘"), any()))
                .thenReturn(response());
        org.mockito.Mockito.doThrow(new LocationLedgerUnavailableException(
                LocationUsagePurpose.CHATBOT_LOCATION, new IllegalStateException()
        )).when(locationUsageRecorder).record(7L, LocationUsagePurpose.CHATBOT_LOCATION,
                LocationUsageOutcome.USED, null, null);

        mockMvc.perform(ask(locationBody(
                        "37.50123", "127.03912", "25.5",
                        OffsetDateTime.now().minusSeconds(30).toString())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code")
                        .value("CHATBOT_MESSAGE_ACCEPTED"));
    }

    @Test
    void l2_위치가_null이거나_없어도_202이다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenReturn(response());

        mockMvc.perform(ask("{\"content\":\"교통 어때요?\",\"location\":null}"))
                .andExpect(status().isAccepted());
        mockMvc.perform(ask("{\"content\":\"교통 어때요?\"}"))
                .andExpect(status().isAccepted());
        verifyNoInteractions(locationUsageRecorder);
    }

    @Test
    void l3_잘못된_위치는_질문을_막지_않고_202로_무시한다() throws Exception {
        when(askService.ask(eq(15L), eq(41L), eq(7L), any(), any()))
                .thenReturn(response());
        String now = OffsetDateTime.now().toString();

        for (String body : List.of(
                locationBody("90.1", "127.0", "10", now),
                locationBody("37.5", "180.1", "10", now),
                locationBody("37.5", "127.0", "-1", now),
                locationBody("37.5", "127.0", "1000.5", now),
                locationBody("37.5", "127.0", "10",
                        OffsetDateTime.now().plusMinutes(5).toString()),
                locationBody("37.5", "127.0", "10",
                        OffsetDateTime.now().minusMinutes(11).toString()),
                locationBody("37.5", "127.0", "10", "어제"),
                "{\"content\":\"질문\",\"location\":{\"latitude\":37.5}}",
                "{\"content\":\"질문\",\"location\":\"서울\"}")) {
            mockMvc.perform(ask(body))
                    .andExpect(status().isAccepted());
        }
        // 버린 위치는 장소 검색 기준 좌표로 넘기지 않는다(단지 중심 기준).
        org.mockito.Mockito.verify(askService, org.mockito.Mockito.never()).ask(
                any(), any(), any(), any(), org.mockito.ArgumentMatchers.notNull());
    }

    @Test
    void l4_빈_질문은_위치가_유효해도_400이다() throws Exception {
        mockMvc.perform(ask("{\"content\":\"  \",\"location\":{\"latitude\":37.5,"
                        + "\"longitude\":127.0,\"accuracy\":10,\"capturedAt\":\""
                        + OffsetDateTime.now() + "\"}}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(askService);
    }

    private ChatbotMessageCreateResponse response() {
        return new ChatbotMessageCreateResponse(
                41L,
                new BasisPolicyBody("REPORT", "리포트 기반", 48L),
                new MessageBody(
                        53L, "USER", "교통 어때요?", "COMPLETED",
                        "NONE", null, List.of(), null, CREATED_AT, CREATED_AT
                ),
                new MessageBody(
                        54L, "ASSISTANT", null, "PENDING",
                        "REPORT", "리포트 기반", List.of(), null,
                        CREATED_AT, null
                ),
                new PollingBody(
                        "/api/v1/apartments/15/chatbot/conversations/41/messages",
                        2500
                )
        );
    }
}
