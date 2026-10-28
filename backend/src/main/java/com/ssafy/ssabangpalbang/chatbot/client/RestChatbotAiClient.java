package com.ssafy.ssabangpalbang.chatbot.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotAiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.regex.Pattern;

/**
 * FastAPI {@code POST /internal/v1/chatbot/answers} RestClient 구현체다.
 * 중복 답변이 더 나쁘므로 자동 재시도하지 않는다.
 */
@Slf4j
@RequiredArgsConstructor
public class RestChatbotAiClient implements ChatbotAiClient {

    /** 로그에 남겨도 되는 코드 형식이다. 응답 본문의 다른 내용은 읽지 않는다. */
    private static final Pattern ERROR_CODE = Pattern.compile("[A-Z][A-Z0-9_]{2,39}");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final RestClient restClient;
    private final ChatbotAiProperties properties;

    @Override
    public ChatbotAiAnswerResponse generateAnswer(
            ChatbotAiAnswerRequest request
    ) {
        try {
            ChatbotAiAnswerResponse response = restClient.post()
                    .uri(properties.answerPath())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ChatbotAiAnswerResponse.class);

            if (response == null) {
                throw new ChatbotAiException("AI 서비스가 빈 응답을 반환했습니다.");
            }
            return response;
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            String errorCode = errorCode(exception);
            boolean disabled = ChatbotAiException.RAG_DISABLED.equals(errorCode);
            // 원인 예외는 붙이지 않는다. 메시지에 AI 응답 본문(내부 예외 문자열)이 들어 있어 로그로 새어 나간다.
            throw new ChatbotAiException(
                    "AI 서비스가 HTTP "
                            + status
                            + (errorCode == null ? "" : "(" + errorCode + ")")
                            + "를 반환했습니다.",
                    null,
                    !disabled && (exception.getStatusCode().is5xxServerError()
                            || status == 408
                            || status == 429),
                    errorCode
            );
        } catch (ResourceAccessException exception) {
            throw new ChatbotAiException(
                    "AI 서비스에 연결하지 못했습니다.",
                    exception,
                    true
            );
        }
    }

    /** FastAPI 오류 본문 {@code {"detail":{"code":...}}}의 코드만 꺼낸다. */
    private static String errorCode(RestClientResponseException exception) {
        try {
            JsonNode code = OBJECT_MAPPER
                    .readTree(exception.getResponseBodyAsByteArray())
                    .path("detail")
                    .path("code");
            if (code.isTextual() && ERROR_CODE.matcher(code.asText()).matches()) {
                return code.asText();
            }
        } catch (Exception ignored) {
            // 본문이 JSON이 아니면 코드 없이 상태만 쓴다.
        }
        return null;
    }
}
