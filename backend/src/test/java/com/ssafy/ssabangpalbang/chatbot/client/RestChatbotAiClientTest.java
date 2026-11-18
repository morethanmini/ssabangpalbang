package com.ssafy.ssabangpalbang.chatbot.client;

import com.ssafy.ssabangpalbang.chatbot.config.ChatbotAiProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class RestChatbotAiClientTest {

    private static final String ANSWER_URL =
            "http://localhost:8000/internal/v1/chatbot/answers";

    private MockRestServiceServer server;
    private RestChatbotAiClient client;

    @BeforeEach
    void setUp() {
        ChatbotAiProperties properties = new ChatbotAiProperties();
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(properties.baseUrl());
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestChatbotAiClient(builder.build(), properties);
    }

    private ChatbotAiAnswerRequest request() {
        return new ChatbotAiAnswerRequest(15L, "교통 어때요?", "래미안 옥수 리버젠", 41L, 54L);
    }

    private ChatbotAiException failWith(HttpStatus status, String body) {
        server.expect(requestTo(ANSWER_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(status)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body));
        return catchThrowableOfType(
                ChatbotAiException.class,
                () -> client.generateAnswer(request())
        );
    }

    @Test
    void RAG_비활성_503은_재시도하지_않는_비활성_실패다() {
        ChatbotAiException exception = failWith(
                HttpStatus.SERVICE_UNAVAILABLE,
                """
                {"detail":{"code":"RAG_DISABLED","message":"Database-backed chatbot answers are disabled"}}
                """
        );

        assertThat(exception.getErrorCode()).isEqualTo("RAG_DISABLED");
        assertThat(exception.isDisabled()).isTrue();
        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getMessage()).contains("503").contains("RAG_DISABLED");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"WEB_SEARCH_TIMEOUT", "WEB_SEARCH_UNAVAILABLE"})
    void 웹_검색_장애_502는_재시도_가능한_웹_검색_실패다(String code) {
        ChatbotAiException exception = failWith(
                HttpStatus.BAD_GATEWAY,
                "{\"detail\":{\"code\":\"" + code + "\",\"message\":\"Chatbot answer generation failed\"}}"
        );

        assertThat(exception.getErrorCode()).isEqualTo(code);
        assertThat(exception.isWebSearchFailure()).isTrue();
        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.isDisabled()).isFalse();
    }

    @Test
    void 코드가_있는_502는_재시도_가능하고_본문_메시지는_남기지_않는다() {
        ChatbotAiException exception = failWith(
                HttpStatus.BAD_GATEWAY,
                """
                {"detail":{"code":"RAG_DB_FAILED","message":"connection to server at \\"postgres\\" failed for user \\"rag_reader\\""}}
                """
        );

        assertThat(exception.getErrorCode()).isEqualTo("RAG_DB_FAILED");
        assertThat(exception.isDisabled()).isFalse();
        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getMessage())
                .doesNotContain("postgres")
                .doesNotContain("rag_reader");
        assertThat(exception.getCause()).isNull();
    }

    @Test
    void 형식이_다른_코드와_JSON이_아닌_본문은_코드없이_상태만_쓴다() {
        ChatbotAiException invalidCode = failWith(
                HttpStatus.BAD_GATEWAY,
                """
                {"detail":{"code":"질문 원문이 들어간 값","message":"x"}}
                """
        );
        server.reset();
        ChatbotAiException plain = failWith(
                HttpStatus.SERVICE_UNAVAILABLE,
                "<html>Service Unavailable</html>"
        );

        assertThat(invalidCode.getErrorCode()).isNull();
        assertThat(invalidCode.getMessage()).doesNotContain("질문");
        assertThat(plain.getErrorCode()).isNull();
        assertThat(plain.isRetryable()).isTrue();
    }

    @Test
    void 요청_검증_422는_재시도하지_않는다() {
        ChatbotAiException exception = failWith(
                HttpStatus.UNPROCESSABLE_ENTITY,
                """
                {"detail":[{"type":"missing","loc":["body","question"]}]}
                """
        );

        assertThat(exception.getErrorCode()).isNull();
        assertThat(exception.isRetryable()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
            "408, true",
            "429, true",
            "500, true",
            "400, false",
            "404, false"
    })
    void 코드가_없으면_기존_상태별_재시도_분류를_유지한다(int status, boolean retryable) {
        ChatbotAiException exception = failWith(HttpStatus.valueOf(status), "");

        assertThat(exception.getErrorCode()).isNull();
        assertThat(exception.isRetryable()).isEqualTo(retryable);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"detail\":\"Not Found\"}",
            "{\"detail\":{\"code\":503}}",
            "{\"detail\":{\"code\":\"rag_disabled\"}}",
            "{\"detail\":{\"code\":\"ABCDEFGHIJKLMNOPQRSTUVWXYZ_ABCDEFGHIJKLMNO\"}}"
    })
    void 형식에_맞지_않는_detail은_코드로_쓰지_않는다(String body) {
        ChatbotAiException exception = failWith(HttpStatus.SERVICE_UNAVAILABLE, body);

        assertThat(exception.getErrorCode()).isNull();
        assertThat(exception.isDisabled()).isFalse();
        assertThat(exception.isRetryable()).isTrue();
    }

    @Test
    void 연결_실패는_재시도_가능한_실패다() {
        server.expect(requestTo(ANSWER_URL))
                .andRespond(withException(new java.net.SocketTimeoutException("Read timed out")));

        ChatbotAiException exception = catchThrowableOfType(
                ChatbotAiException.class,
                () -> client.generateAnswer(request())
        );

        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getErrorCode()).isNull();
        assertThat(exception.getCause()).isInstanceOf(ResourceAccessException.class);
    }
}
