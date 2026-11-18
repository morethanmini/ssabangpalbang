package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPhotoProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PhotoBody;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotPublicPhotoRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotPublicPhotoRepository.ServablePhoto;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 챗봇 답변에 붙이는 임장 공개 사진(AI-012)이다.
 *
 * <p>답변을 저장할 때 {@link #selectRefsJson}으로 참조(사본 ID·범주)만 고르고, 조회할 때마다
 * {@link #resolve}가 살아 있는 공개본·내보낼 수 있는 사본인지 다시 확인해 URL을 발급한다.
 * 그래서 철회된 사진은 이전 대화에서도 다시 보이지 않는다. 승인된 비식별 사본만 다루며 원본은 조회하지 않는다.</p>
 */
@Slf4j
@Service
@EnableConfigurationProperties(ChatbotPhotoProperties.class)
public class ChatbotPublicPhotoService {

    private static final TypeReference<List<PhotoRef>> REF_LIST_TYPE = new TypeReference<>() {
    };

    private final ChatbotPublicPhotoRepository repository;
    private final MediaAccessUrlProvider mediaAccessUrlProvider;
    private final ChatbotPhotoProperties properties;
    private final ObjectMapper objectMapper;

    public ChatbotPublicPhotoService(
            ChatbotPublicPhotoRepository repository,
            MediaAccessUrlProvider mediaAccessUrlProvider,
            ChatbotPhotoProperties properties,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.mediaAccessUrlProvider = mediaAccessUrlProvider;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * 질문에 맞는 공개 사진 참조를 JSON으로 돌려준다. 사진 질문이 아니거나 맞는 사진이 없으면 null이다.
     * 사진 선택이 실패해도 텍스트 답변은 그대로 나가야 하므로 예외를 던지지 않는다.
     */
    public String selectRefsJson(Long apartmentId, String question) {
        return selectRefsJson(apartmentId, question, List.of());
    }

    /** citedReportIds: 답변이 근거로 인용한 리포트. 그 리포트의 사진을 먼저 고른다. */
    public String selectRefsJson(Long apartmentId, String question, Collection<Long> citedReportIds) {
        if (!ChatbotPhotoQuestionMatcher.isPhotoQuestion(question)) {
            return null;
        }
        try {
            List<ServablePhoto> selected = ChatbotPhotoQuestionMatcher.select(
                    question,
                    repository.findServableByApartment(apartmentId),
                    properties.maxCount(),
                    citedReportIds
            );
            if (selected.isEmpty()) {
                return null;
            }
            return objectMapper.writeValueAsString(selected.stream()
                    .map(photo -> new PhotoRef(photo.derivativeId(), photo.category()))
                    .toList());
        } catch (Exception exception) {
            log.warn("챗봇 사진 선택에 실패했습니다. apartmentId={}", apartmentId, exception);
            return null;
        }
    }

    /** 저장된 참조 중 지금도 내보낼 수 있는 사진만 URL과 함께 돌려준다. 하나도 없으면 빈 목록이다. */
    public Map<Long, List<PhotoBody>> resolveAll(Long apartmentId, Map<Long, String> refsJsonByMessageId) {
        Map<Long, List<PhotoRef>> refsByMessage = new LinkedHashMap<>();
        refsJsonByMessageId.forEach((messageId, json) -> {
            List<PhotoRef> refs = parse(json);
            if (!refs.isEmpty()) {
                refsByMessage.put(messageId, refs);
            }
        });
        if (refsByMessage.isEmpty()) {
            return Map.of();
        }
        try {
            List<Long> derivativeIds = refsByMessage.values().stream()
                    .flatMap(List::stream)
                    .map(PhotoRef::derivativeId)
                    .distinct()
                    .toList();
            Map<Long, ServablePhoto> servable = repository
                    .findServableByDerivativeIds(apartmentId, derivativeIds)
                    .stream()
                    .collect(Collectors.toMap(ServablePhoto::derivativeId, photo -> photo, (a, b) -> a));
            Map<Long, MediaAccessUrl> urls = mediaAccessUrlProvider.issueAll(servable.values().stream()
                    .map(ServablePhoto::derivativeFileId)
                    .distinct()
                    .toList());
            Map<Long, List<PhotoBody>> result = new LinkedHashMap<>();
            refsByMessage.forEach((messageId, refs) -> {
                List<PhotoBody> photos = refs.stream()
                        .map(ref -> servable.get(ref.derivativeId()))
                        .filter(photo -> photo != null && urls.get(photo.derivativeFileId()) != null)
                        .map(photo -> toBody(apartmentId, photo, urls.get(photo.derivativeFileId())))
                        .toList();
                result.put(messageId, photos);
            });
            return result;
        } catch (Exception exception) {
            // 사진을 못 붙여도 대화 조회는 되어야 한다. 확인하지 못한 사진은 내보내지 않는다.
            log.warn("챗봇 사진 확인에 실패했습니다. apartmentId={}", apartmentId, exception);
            return Map.of();
        }
    }

    private static PhotoBody toBody(Long apartmentId, ServablePhoto photo, MediaAccessUrl url) {
        return new PhotoBody(
                photo.derivativeId(),
                url.url(),
                url.expiresAt(),
                photo.category(),
                photo.reportId(),
                apartmentId,
                photo.visitedOn(),
                photo.category() + " 임장 사진 · " + photo.visitedOn()
        );
    }

    private List<PhotoRef> parse(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, REF_LIST_TYPE);
        } catch (Exception exception) {
            log.warn("챗봇 사진 참조를 읽지 못했습니다.", exception);
            return List.of();
        }
    }

    record PhotoRef(Long derivativeId, String category) {
    }
}
