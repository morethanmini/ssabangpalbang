package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.aiexecution.AiCallDisclosure;
import com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 챗봇 assistant 메시지의 AI 생성 표시(AI-014 3단계)를 저장된 사실만으로 정한다.
 *
 * <p>챗봇에는 실행 기록(ai_execution_run)이 없다. 메시지 상태와 AI가 돌려준 답변 생성 방식
 * ({@code generation_json.mode})만 쓴다. 기록이 보장하지 않는 것은 추측하지 않고 UNKNOWN이다.</p>
 * <ul>
 *   <li>LLM: 최종 답변이 LLM 출력 → AI_GENERATED·CALLED</li>
 *   <li>TRANSACTION: 실거래 집계로만 만든 답변. AI 서버가 질의 재작성·LLM 호출 전에 분기한다 →
 *       DEFAULT_FORM·NOT_CALLED</li>
 *   <li>STATIC: 근거 부족 안내 고정 문구. 그 전에 질의 재작성 LLM이 호출됐을 수 있다 →
 *       DEFAULT_FORM·UNKNOWN('미호출'로 단정하지 않는다)</li>
 *   <li>FAILED: 호출 전·후 실패를 구분하는 기록이 없다 → FAILED·UNKNOWN</li>
 *   <li>FILTERED: AI 답변이 금칙어 점검(AI-014 P11-D3)에 걸려 고정 안내로 바꿨다 → DEFAULT_FORM.
 *       AI 결과를 쓰지 않았으므로 AI_GENERATED로 보이지 않는다. 호출 여부는 원래 생성 방식(filteredFrom)으로
 *       정한다: LLM이면 CALLED, TRANSACTION이면 NOT_CALLED, 그 밖은 UNKNOWN</li>
 * </ul>
 * 모델명·provider·프롬프트 버전은 응답에 넣지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatbotAiGenerationResolver {

    private final ObjectMapper objectMapper;

    /** 사용자 질문이면 null이다. */
    public AiGenerationResponse resolve(ChatbotMessage message) {
        if (message == null || !message.isAssistant()) {
            return null;
        }
        return switch (message.getStatus()) {
            case PENDING, PROCESSING -> of(AiGenerationDisplayState.IN_PROGRESS, AiCallDisclosure.UNKNOWN);
            case FAILED -> of(AiGenerationDisplayState.FAILED, AiCallDisclosure.UNKNOWN);
            case COMPLETED -> fromMode(message.getId(), message.getGenerationJson());
        };
    }

    private AiGenerationResponse fromMode(Long messageId, String generationJson) {
        String mode = textOf(messageId, generationJson, "mode");
        if (mode == null) {
            return AiGenerationResponse.unknown();
        }
        return switch (mode) {
            case "LLM" -> of(AiGenerationDisplayState.AI_GENERATED, AiCallDisclosure.CALLED);
            case "TRANSACTION" -> of(AiGenerationDisplayState.DEFAULT_FORM, AiCallDisclosure.NOT_CALLED);
            case "STATIC" -> of(AiGenerationDisplayState.DEFAULT_FORM, AiCallDisclosure.UNKNOWN);
            case "FILTERED" -> of(AiGenerationDisplayState.DEFAULT_FORM, filteredAiCall(
                    textOf(messageId, generationJson, "filteredFrom")));
            default -> {
                // 새 생성 방식이 생기면 판정표를 갱신해야 한다. 생성 방식 이름만 남긴다.
                log.debug("알 수 없는 챗봇 답변 생성 방식입니다. messageId={}, mode={}", messageId, mode);
                yield AiGenerationResponse.unknown();
            }
        };
    }

    /** 걸러진 답변의 AI 호출 공개. 원래 생성 방식이 보장하는 사실만 쓴다. */
    private static AiCallDisclosure filteredAiCall(String filteredFrom) {
        if ("LLM".equals(filteredFrom)) {
            return AiCallDisclosure.CALLED;
        }
        if ("TRANSACTION".equals(filteredFrom)) {
            return AiCallDisclosure.NOT_CALLED;
        }
        return AiCallDisclosure.UNKNOWN;
    }

    private String textOf(Long messageId, String generationJson, String field) {
        if (generationJson == null || generationJson.isBlank()) {
            return null;
        }
        try {
            JsonNode value = objectMapper.readTree(generationJson).path(field);
            return value.isTextual() ? value.asText() : null;
        } catch (Exception exception) {
            // 저장 값이 깨졌으면 표시를 추측하지 않는다. 원문·예외 메시지는 남기지 않는다.
            log.warn(
                    "챗봇 답변 생성 방식을 읽지 못했습니다. messageId={}, error={}",
                    messageId,
                    exception.getClass().getSimpleName()
            );
            return null;
        }
    }

    private static AiGenerationResponse of(AiGenerationDisplayState state, AiCallDisclosure aiCall) {
        return new AiGenerationResponse(state, aiCall);
    }
}
