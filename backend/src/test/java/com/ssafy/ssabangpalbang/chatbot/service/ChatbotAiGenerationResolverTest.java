package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.aiexecution.AiCallDisclosure;
import com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessage;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessageRole;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessageStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class ChatbotAiGenerationResolverTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ChatbotAiGenerationResolver resolver = new ChatbotAiGenerationResolver(objectMapper);

    @ParameterizedTest(name = "{0} → {1}/{2}")
    @CsvSource({
            "'{\"mode\":\"LLM\",\"provider\":\"p\",\"modelName\":\"m\"}', AI_GENERATED, CALLED",
            // 실거래 답변은 AI 서버가 LLM 호출 전에 집계로만 만든다.
            "'{\"mode\":\"TRANSACTION\"}', DEFAULT_FORM, NOT_CALLED",
            // 근거 부족 안내는 그 전에 질의 재작성 LLM이 돌았을 수 있어 '미호출'로 단정하지 않는다.
            "'{\"mode\":\"STATIC\"}', DEFAULT_FORM, UNKNOWN",
            // 금칙어 점검으로 고정 안내로 바꾼 답변은 AI 결과를 쓰지 않았으므로 AI로 생성됨이 아니다(AI-014 P11-D3).
            "'{\"mode\":\"FILTERED\",\"filteredFrom\":\"LLM\"}', DEFAULT_FORM, CALLED",
            "'{\"mode\":\"FILTERED\",\"filteredFrom\":\"TRANSACTION\"}', DEFAULT_FORM, NOT_CALLED",
            "'{\"mode\":\"FILTERED\",\"filteredFrom\":\"STATIC\"}', DEFAULT_FORM, UNKNOWN",
            "'{\"mode\":\"FILTERED\"}', DEFAULT_FORM, UNKNOWN",
            "'{\"mode\":\"CACHED\"}', UNKNOWN, UNKNOWN",
            "'{\"provider\":\"p\"}', UNKNOWN, UNKNOWN",
            "'{\"mode\":1}', UNKNOWN, UNKNOWN",
            "'{깨진 json', UNKNOWN, UNKNOWN"
    })
    void 완료된_답변은_저장된_생성_방식만으로_표시를_정한다(
            String generationJson,
            AiGenerationDisplayState state,
            AiCallDisclosure aiCall
    ) {
        AiGenerationResponse result = resolver.resolve(
                assistant(ChatbotMessageStatus.COMPLETED, generationJson));

        assertThat(result.state()).isEqualTo(state);
        assertThat(result.aiCall()).isEqualTo(aiCall);
    }

    @Test
    void 생성_방식이_저장되지_않은_과거_답변은_이력_확인_불가다() {
        AiGenerationResponse result = resolver.resolve(
                assistant(ChatbotMessageStatus.COMPLETED, null));

        assertThat(result.state()).isEqualTo(AiGenerationDisplayState.UNKNOWN);
        assertThat(result.aiCall()).isEqualTo(AiCallDisclosure.UNKNOWN);
    }

    @Test
    void 실패한_답변은_호출_여부를_알_수_없어_FAILED와_UNKNOWN이다() {
        AiGenerationResponse result = resolver.resolve(
                assistant(ChatbotMessageStatus.FAILED, "{\"mode\":\"LLM\"}"));

        assertThat(result.state()).isEqualTo(AiGenerationDisplayState.FAILED);
        assertThat(result.aiCall()).isEqualTo(AiCallDisclosure.UNKNOWN);
    }

    @ParameterizedTest
    @CsvSource({"PENDING", "PROCESSING"})
    void 생성_중인_답변은_IN_PROGRESS다(ChatbotMessageStatus status) {
        AiGenerationResponse result = resolver.resolve(assistant(status, null));

        assertThat(result.state()).isEqualTo(AiGenerationDisplayState.IN_PROGRESS);
        assertThat(result.aiCall()).isEqualTo(AiCallDisclosure.UNKNOWN);
    }

    @Test
    void 사용자_질문에는_표시가_없다() {
        ChatbotMessage question = ChatbotMessage.userQuestion(1L, "주차장 어때요?", null);

        assertThat(resolver.resolve(question)).isNull();
        assertThat(resolver.resolve(null)).isNull();
    }

    @Test
    void 응답_직렬화에_모델명과_프롬프트가_들어가지_않는다() throws Exception {
        AiGenerationResponse result = resolver.resolve(assistant(
                ChatbotMessageStatus.COMPLETED,
                "{\"mode\":\"LLM\",\"provider\":\"prov-x\",\"modelName\":\"model-x\","
                        + "\"modelVersion\":\"ver-x\",\"promptVersion\":\"prompt-x\"}"));

        String json = objectMapper.writeValueAsString(result);

        assertThat(json).isEqualTo("{\"state\":\"AI_GENERATED\",\"aiCall\":\"CALLED\"}");
    }

    private static ChatbotMessage assistant(ChatbotMessageStatus status, String generationJson) {
        ChatbotMessage message = BeanUtils.instantiateClass(ChatbotMessage.class);
        ReflectionTestUtils.setField(message, "id", 9L);
        ReflectionTestUtils.setField(message, "conversationId", 1L);
        ReflectionTestUtils.setField(message, "role", ChatbotMessageRole.ASSISTANT);
        ReflectionTestUtils.setField(message, "status", status);
        ReflectionTestUtils.setField(message, "generationJson", generationJson);
        return message;
    }
}
