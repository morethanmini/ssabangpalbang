package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerRequest;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiClient;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiException;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessage;
import com.ssafy.ssabangpalbang.chatbot.integration.ChatbotAnswerRequestedEvent;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotConversationRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotMessageRepository;
import com.ssafy.ssabangpalbang.moderation.text.AiOutputModerationPolicy;
import com.ssafy.ssabangpalbang.moderation.text.TextModerationReason;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 답변 생성의 트랜잭션 경계다.
 *
 * <p>{@link ChatbotAnswerWorker}와 <b>별도 빈이어야 한다</b>. 같은 클래스에 두고
 * 자기 자신을 호출하면 프록시를 거치지 않아 {@code @Transactional}이 적용되지 않고,
 * 변경 감지가 일어나지 않아 메시지가 영영 {@code PENDING}으로 남는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatbotAnswerWriter {

    /** 사용자에게 그대로 보이는 문구다. 내부 오류 내용을 넣지 않는다. */
    static final String GENERIC_FAIL_REASON =
            "답변을 생성하지 못했습니다. 잠시 후 다시 질문해 주세요.";

    /** AI가 기능 비활성(RAG_DISABLED)으로 거절했을 때다. 다시 질문해도 같으므로 재시도를 권하지 않는다. */
    static final String UNAVAILABLE_FAIL_REASON =
            "현재 챗봇 답변 기능을 사용할 수 없습니다.";

    /** 웹 검색 장애·시간 초과로 근거를 확인하지 못했다. "근거 없음"과 구분하고 다시 질문하도록 안내한다. */
    static final String WEB_SEARCH_FAIL_REASON =
            "지금 웹 자료를 확인하지 못했습니다. 잠시 후 다시 질문해 주세요.";

    /**
     * AI 답변이 금칙어 점검(AI-014 P11-D3)에 걸렸을 때 원문 대신 보여 주는 고정 안내다.
     * 걸린 표현이나 사유는 사용자에게 보이지 않는다.
     */
    static final String FILTERED_ANSWER =
            "이 답변에는 안내할 수 없는 표현이 있어 보여 드리지 않았어요. 질문을 바꿔 다시 물어봐 주세요.";

    /** 금칙어 점검으로 대체한 답변의 generation_json.mode. 원래 생성 방식은 filteredFrom에 남긴다. */
    static final String FILTERED_MODE = "FILTERED";

    private final ChatbotAiClient aiClient;
    private final ChatbotMessageRepository messageRepository;
    private final ChatbotConversationRepository conversationRepository;
    private final ObjectMapper objectMapper;
    private final ChatbotPublicPhotoService publicPhotoService;
    private final ChatbotSourceValidator sourceValidator;
    private final ChatbotPlaceAnswerService placeAnswerService;
    private final AiOutputModerationPolicy aiOutputModerationPolicy;

    @Transactional
    public void generate(ChatbotAnswerRequestedEvent event) {
        generate(event, false);
    }

    /** 유실 이벤트 복구 시 AI 일시 장애는 FAILED로 확정하지 않고 다시 시도한다. */
    @Transactional
    public void recover(ChatbotAnswerRequestedEvent event) {
        generate(event, true);
    }

    private void generate(
            ChatbotAnswerRequestedEvent event,
            boolean deferRetryableFailure
    ) {
        ChatbotMessage message = loadAssistantMessage(
                event.assistantMessageId()
        );
        if (message == null) {
            return;
        }
        message.markProcessing();

        ChatbotAiAnswerResponse response;
        try {
            response = aiClient.generateAnswer(new ChatbotAiAnswerRequest(
                    event.apartmentId(),
                    event.question(),
                    event.apartmentName(),
                    event.conversationId(),
                    event.assistantMessageId()
            ));
        } catch (RuntimeException exception) {
            ChatbotAiException aiException =
                    exception instanceof ChatbotAiException found ? found : null;
            log.warn(
                    "AI 답변 호출이 실패했습니다. messageId={}, aiErrorCode={}, retryable={}",
                    event.assistantMessageId(),
                    aiException == null ? null : aiException.getErrorCode(),
                    aiException != null && aiException.isRetryable(),
                    exception
            );
            // 웹 검색 장애(키·쿼터 소진 포함)는 몇 분 안에 풀린다는 보장이 없다. 유실 복구가 PENDING으로
            // 되돌려 계속 다시 부르면 LLM·외부 검색 호출만 반복되므로 바로 FAILED로 끝내고 사용자가 다시 묻게 한다.
            // 장소 검색에 넘긴 내 위치는 이 답변에서 쓰지 못하고 버린다(재시도는 단지 중심 기준).
            placeAnswerService.recordDiscardedLocation(event.currentLocation());
            if (deferRetryableFailure
                    && aiException != null
                    && aiException.isRetryable()
                    && !aiException.isWebSearchFailure()) {
                message.deferRetry(Instant.now());
                return;
            }
            failAndTouch(
                    message,
                    event.conversationId(),
                    failReasonOf(aiException)
            );
            return;
        }

        // 빈 답변을 COMPLETED로 저장하면 DB CHECK가 거절한다.
        if (response == null || !response.hasAnswer()) {
            log.warn(
                    "AI가 빈 답변을 반환했습니다. messageId={}",
                    event.assistantMessageId()
            );
            placeAnswerService.recordDiscardedLocation(event.currentLocation());
            failAndTouch(message, event.conversationId(), GENERIC_FAIL_REASON);
            return;
        }

        Instant completedAt = Instant.now();
        // AI가 만든 문장에 커뮤니티 금칙어(욕설·불법 홍보·메신저 링크 등)가 있으면 원문을 저장하지 않고
        // 고정 안내로 바꾼다(AI-014 P11-D3). 사유 코드만 남기고 원문은 남기지 않는다.
        List<TextModerationReason> harmful = aiOutputModerationPolicy.harmfulReasons(response.answer());
        if (!harmful.isEmpty()) {
            log.info(
                    "AI 답변이 금칙어 점검에 걸려 기본 안내로 대체했습니다. messageId={}, reasons={}",
                    event.assistantMessageId(),
                    harmful
            );
            completeFiltered(message, event, response, completedAt);
            return;
        }
        // 근거 판정은 AI-009 결과를 따른다. 단, 서버 검증에서 출처가 모두 버려지면 근거 없음(NONE)으로 저장한다(BE-001).
        ChatbotSourceValidator.Result validated = withoutHarmfulWebTitles(
                event.assistantMessageId(),
                sourceValidator.validate(event.apartmentId(), response, completedAt)
        );
        message.complete(
                response.answer(),
                validated.basisType(),
                validated.basisLabel(),
                serializeSources(validated.sources()),
                completedAt
        );
        // 답변이 근거로 인용한(서버 검증을 통과한) 리포트의 사진을 먼저 고른다(AI-012).
        message.attachPhotoRefs(publicPhotoService.selectRefsJson(
                event.apartmentId(),
                event.question(),
                validated.reportIds()
        ));
        // 장소 질문이면 실제 카카오 검색 결과만 붙인다(BE-002). 검색 실패는 답변을 실패시키지 않는다.
        message.attachPlaces(placeAnswerService.searchJson(
                event.apartmentId(),
                event.question(),
                event.currentLocation(),
                completedAt
        ));
        message.attachGeneration(serializeGeneration(response));
        logFailedRetrievals(event, response);
        touchConversation(event.conversationId(), completedAt);
    }

    /**
     * 걸린 답변은 출처·사진 없이(근거 없음) 고정 안내로 완료한다. 장소 카드는 AI 문장이 아니라 카카오 원본이라 그대로 붙인다.
     * 생성 정보는 mode=FILTERED와 원래 생성 방식(filteredFrom)으로 남겨, AI 결과를 쓰지 않았음을 표시가 알 수 있게 한다.
     */
    private void completeFiltered(
            ChatbotMessage message,
            ChatbotAnswerRequestedEvent event,
            ChatbotAiAnswerResponse response,
            Instant completedAt
    ) {
        message.complete(
                FILTERED_ANSWER,
                ChatbotSourceValidator.NONE_BASIS_TYPE,
                null,
                serializeSources(List.of()),
                completedAt
        );
        message.attachPlaces(placeAnswerService.searchJson(
                event.apartmentId(),
                event.question(),
                event.currentLocation(),
                completedAt
        ));
        message.attachGeneration(serializeFilteredGeneration(response.generation()));
        touchConversation(event.conversationId(), completedAt);
    }

    /**
     * AI-014 P11-D3: 웹 출처 제목에 금칙어(메신저 초대 링크·불법 홍보)가 있으면 그 출처만 뺀다. 답변은 그대로다.
     * 출처가 모두 빠지면 서버 출처 검증과 같이 근거 없음(NONE)으로 저장한다. 로그에는 개수만 남긴다.
     */
    private ChatbotSourceValidator.Result withoutHarmfulWebTitles(Long messageId, ChatbotSourceValidator.Result validated) {
        List<ChatbotSourceValidator.StoredSource> kept = validated.sources().stream()
                .filter(source -> !("WEB".equals(source.sourceType())
                        && aiOutputModerationPolicy.isHarmful(source.title())))
                .toList();
        int dropped = validated.sources().size() - kept.size();
        if (dropped == 0) {
            return validated;
        }
        log.info("금칙어가 있는 웹 출처를 뺐습니다. messageId={}, dropped={}", messageId, dropped);
        if (kept.isEmpty()) {
            return new ChatbotSourceValidator.Result(
                    ChatbotSourceValidator.NONE_BASIS_TYPE, null, List.of(), validated.reportIds());
        }
        return new ChatbotSourceValidator.Result(
                validated.basisType(), validated.basisLabel(), kept, validated.reportIds());
    }

    private String serializeFilteredGeneration(ChatbotAiAnswerResponse.Generation generation) {
        Map<String, String> filtered = new LinkedHashMap<>();
        filtered.put("mode", FILTERED_MODE);
        filtered.put("filteredFrom", generation == null ? null : generation.mode());
        if (generation != null) {
            filtered.put("provider", generation.provider());
            filtered.put("modelName", generation.modelName());
            filtered.put("modelVersion", generation.modelVersion());
            filtered.put("promptVersion", generation.promptVersion());
        }
        try {
            return objectMapper.writeValueAsString(filtered);
        } catch (Exception exception) {
            throw new IllegalStateException("답변 생성 정보 직렬화에 실패했습니다.", exception);
        }
    }

    private static String failReasonOf(ChatbotAiException aiException) {
        if (aiException == null) {
            return GENERIC_FAIL_REASON;
        }
        if (aiException.isDisabled()) {
            return UNAVAILABLE_FAIL_REASON;
        }
        return aiException.isWebSearchFailure() ? WEB_SEARCH_FAIL_REASON : GENERIC_FAIL_REASON;
    }

    /** 생성 트랜잭션이 통째로 실패했을 때 실패만 별도로 기록한다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Long assistantMessageId) {
        messageRepository.findByIdForUpdate(assistantMessageId).ifPresent(message -> {
            if (message.isInProgressAssistant()) {
                Instant failedAt = Instant.now();
                message.fail(GENERIC_FAIL_REASON, failedAt);
                touchConversation(message.getConversationId(), failedAt);
            }
        });
    }

    private ChatbotMessage loadAssistantMessage(Long assistantMessageId) {
        Optional<ChatbotMessage> found =
                messageRepository.findPendingAssistantByIdForUpdateSkipLocked(
                        assistantMessageId
                );
        if (found.isEmpty()) {
            log.debug(
                    "답변 대상 PENDING 메시지가 없거나 이미 처리 중입니다. messageId={}",
                    assistantMessageId
            );
            return null;
        }
        ChatbotMessage message = found.get();
        return message;
    }

    private void failAndTouch(
            ChatbotMessage message,
            Long conversationId,
            String failReason
    ) {
        Instant completedAt = Instant.now();
        message.fail(failReason, completedAt);
        touchConversation(conversationId, completedAt);
    }

    private void touchConversation(Long conversationId, Instant completedAt) {
        conversationRepository.findById(conversationId)
                .ifPresent(conversation ->
                        conversation.touchLastMessageAt(completedAt));
    }

    /** 서버 검증을 통과한 출처를 직렬화한다. 키 이름은 기존 {@code sources_json}과 같다. */
    private String serializeSources(List<ChatbotSourceValidator.StoredSource> sources) {
        try {
            return objectMapper.writeValueAsString(sources);
        } catch (Exception exception) {
            log.warn("출처 직렬화에 실패했습니다.", exception);
            return null;
        }
    }

    /**
     * 근거는 있지만 일부 조회가 실패한 답변(PARTIAL 후보)은 저장 필드가 없어 로그로만 남긴다.
     * 조회 종류·상태만 남기고 질문·URL은 남기지 않는다.
     */
    private void logFailedRetrievals(ChatbotAnswerRequestedEvent event, ChatbotAiAnswerResponse response) {
        List<ChatbotAiAnswerResponse.Retrieval> failed = response.retrievalsOrEmpty().stream()
                .filter(ChatbotAiAnswerResponse.Retrieval::failed)
                .filter(ChatbotAiAnswerResponse.Retrieval::knownKind)
                .toList();
        if (!failed.isEmpty()) {
            log.warn(
                    "근거 조회 일부가 실패한 답변을 저장했습니다. messageId={}, failed={}",
                    event.assistantMessageId(),
                    failed.stream().map(item -> item.kind() + "=" + item.status()).toList()
            );
        }
    }

    private String serializeGeneration(ChatbotAiAnswerResponse response) {
        if (response.generation() == null) return null;
        try {
            return objectMapper.writeValueAsString(response.generation());
        } catch (Exception exception) {
            throw new IllegalStateException("답변 생성 정보 직렬화에 실패했습니다.", exception);
        }
    }
}
