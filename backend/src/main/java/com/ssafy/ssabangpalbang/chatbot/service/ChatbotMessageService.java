package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotConversation;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessage;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.MessageBody;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PhotoBody;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.SourceBody;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotConversationRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotMessageRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotSourceReferenceRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatbotMessageService {

    private static final TypeReference<List<SourceBody>> SOURCE_LIST_TYPE =
            new TypeReference<>() {
            };

    private final ChatbotConversationRepository conversationRepository;
    private final ChatbotMessageRepository messageRepository;
    private final ApartmentRepository apartmentRepository;
    private final ObjectMapper objectMapper;
    private final ChatbotPublicPhotoService publicPhotoService;
    private final ChatbotSourceReferenceRepository sourceReferenceRepository;
    private final ChatbotPlaceAnswerService placeAnswerService;
    private final ChatbotAiGenerationResolver aiGenerationResolver;

    @Transactional(readOnly = true)
    public ChatbotMessageListResponse getMessages(
            Long apartmentId,
            Long conversationId,
            Long memberId,
            Long cursor,
            int size
    ) {
        ChatbotConversation conversation = conversationRepository
                .findById(conversationId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.CHATBOT_CONVERSATION_NOT_FOUND
                ));

        if (!conversation.getMemberId().equals(memberId)) {
            throw new BusinessException(
                    ErrorCode.CHATBOT_CONVERSATION_ACCESS_DENIED
            );
        }
        if (!conversation.getApartmentId().equals(apartmentId)) {
            throw new BusinessException(
                    ErrorCode.CHATBOT_APARTMENT_MISMATCH
            );
        }

        Apartment apartment = apartmentRepository.findById(apartmentId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.APARTMENT_NOT_FOUND
                ));

        List<ChatbotMessage> rows = messageRepository.findPage(
                conversationId,
                cursor,
                PageRequest.of(0, size + 1)
        );
        boolean hasNext = rows.size() > size;
        List<ChatbotMessage> page = hasNext
                ? rows.subList(0, size)
                : rows;
        Long nextCursor = hasNext
                ? page.get(page.size() - 1).getId()
                : null;
        Map<Long, String> photoRefs = new HashMap<>();
        page.stream()
                .filter(message -> message.getPhotoRefsJson() != null)
                .forEach(message -> photoRefs.put(message.getId(), message.getPhotoRefsJson()));
        Map<Long, List<PhotoBody>> photos =
                publicPhotoService.resolveAll(apartmentId, photoRefs);
        Map<Long, List<SourceBody>> sources = visibleSources(apartmentId, page);
        List<MessageBody> content = page.stream()
                .map(message -> ChatbotMessageListResponse.messageFrom(
                        message,
                        sources.getOrDefault(message.getId(), List.of()),
                        apartmentId,
                        photos.getOrDefault(message.getId(), List.of()),
                        placeAnswerService.parse(message.getId(), message.getPlacesJson()),
                        aiGenerationResolver.resolve(message)
                ))
                .toList();
        boolean hasResponseInProgress =
                messageRepository.existsInProgress(conversationId);

        return ChatbotMessageListResponse.from(
                conversation,
                apartment,
                content,
                nextCursor,
                hasNext,
                hasResponseInProgress
        );
    }

    /**
     * 저장된 출처를 지금 보여도 되는 것만 남긴다(BE-001). 저장 뒤 스터디가 삭제·취소됐거나 단지가 바뀐 리포트,
     * 서버 검증 이전에 저장된 안전하지 않은 웹 주소는 응답에서 뺀다. 리포트 확인은 페이지 전체를 한 번에 조회한다.
     */
    private Map<Long, List<SourceBody>> visibleSources(Long apartmentId, List<ChatbotMessage> page) {
        Map<Long, List<SourceBody>> parsed = new HashMap<>();
        // 검증 이전 행은 개수 제한이 없어 메시지당 저장 규칙과 같은 상한까지만 본다(IN 목록이 커지지 않게).
        page.forEach(message -> parsed.put(message.getId(), parseSources(message).stream()
                .limit(ChatbotSourceValidator.MAX_SOURCES)
                .toList()));
        Set<Long> visibleReports = sourceReferenceRepository.findDoneReportIds(apartmentId, parsed.values().stream()
                .flatMap(List::stream)
                .filter(source -> source != null && "REPORT".equals(source.sourceType()))
                .map(SourceBody::reportId)
                .filter(Objects::nonNull)
                .distinct()
                .toList());
        Map<Long, List<SourceBody>> visible = new HashMap<>();
        parsed.forEach((messageId, list) -> visible.put(messageId, list.stream()
                .map(source -> visibleOrNull(source, visibleReports))
                .filter(Objects::nonNull)
                .toList()));
        return visible;
    }

    /** 저장 규칙(ChatbotSourceValidator)과 같은 기준으로 다시 보고, 유형에 맞지 않는 필드는 비운다. */
    private static SourceBody visibleOrNull(SourceBody source, Set<Long> visibleReports) {
        String title = source == null ? null : ChatbotSourceValidator.displayableTitleOrNull(source.title());
        if (title == null) {
            return null;
        }
        String sectionLabel = ChatbotSourceValidator.displayableLabelOrNull(source.sectionLabel());
        String type = source.sourceType() == null ? "" : source.sourceType();
        return switch (type) {
            case "REPORT" -> source.reportId() != null
                    && (source.sourceId() == null || source.sourceId().equals(source.reportId()))
                    && visibleReports.contains(source.reportId())
                    ? new SourceBody(type, source.sourceId(), source.reportId(), title, sectionLabel,
                            null, source.observedAt(), source.retrievedAt(), null, null, null)
                    : null;
            case "WEB" -> ChatbotSourceValidator.isSafeWebUrl(source.url())
                    ? new SourceBody(type, null, null, title, sectionLabel,
                            source.url(), source.observedAt(), source.retrievedAt(), null, null, null)
                    : null;
            case "REAL_ESTATE_TRANSACTION" -> new SourceBody(type, null, null, title, sectionLabel,
                    null, source.observedAt(), source.retrievedAt(), null, null, source.transactionFilter());
            default -> null;
        };
    }

    private List<SourceBody> parseSources(ChatbotMessage message) {
        String sourcesJson = message.getSourcesJson();
        if (sourcesJson == null || sourcesJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(sourcesJson, SOURCE_LIST_TYPE);
        } catch (Exception exception) {
            log.warn(
                    "Failed to parse chatbot sources. messageId={}",
                    message.getId(),
                    exception
            );
            return List.of();
        }
    }
}
