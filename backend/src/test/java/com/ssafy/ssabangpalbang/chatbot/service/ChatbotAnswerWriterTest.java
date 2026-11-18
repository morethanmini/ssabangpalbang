package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiClient;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiException;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotConversation;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessage;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessageStatus;
import com.ssafy.ssabangpalbang.chatbot.integration.ChatbotAnswerRequestedEvent;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotConversationRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotMessageRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotSourceReferenceRepository;
import com.ssafy.ssabangpalbang.moderation.text.AiOutputModerationPolicy;
import com.ssafy.ssabangpalbang.moderation.text.CommunityTextModerator;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatbotAnswerWriterTest {

    private static final Long CONVERSATION_ID = 41L;
    private static final Long MESSAGE_ID = 54L;
    private static final String ANSWER = "옥수역까지 도보 8분으로 기록돼 있습니다.";

    @Mock
    private ChatbotAiClient aiClient;
    @Mock
    private ChatbotMessageRepository messageRepository;
    @Mock
    private ChatbotConversationRepository conversationRepository;
    @Mock
    private ChatbotPublicPhotoService publicPhotoService;
    @Mock
    private ChatbotSourceReferenceRepository referenceRepository;
    @Mock
    private ChatbotPlaceAnswerService placeAnswerService;

    private ChatbotAnswerWriter writer;
    private ChatbotMessage message;
    private ChatbotConversation conversation;

    @BeforeEach
    void setUp() {
        writer = new ChatbotAnswerWriter(
                aiClient,
                messageRepository,
                conversationRepository,
                new ObjectMapper(),
                publicPhotoService,
                new ChatbotSourceValidator(referenceRepository),
                placeAnswerService,
                new AiOutputModerationPolicy(new CommunityTextModerator(new PublicTextPrivacyInspector()))
        );
        // 기본: 단지 15의 완료 리포트는 48뿐이다(BE-001 서버 출처 검증).
        when(referenceRepository.findDoneReportIds(any(), any())).thenAnswer(invocation -> {
            java.util.Collection<Long> ids = invocation.getArgument(1);
            return ids.contains(48L) ? java.util.Set.of(48L) : java.util.Set.of();
        });
        message = ChatbotMessage.assistantPlaceholder(CONVERSATION_ID);
        ReflectionTestUtils.setField(message, "id", MESSAGE_ID);
        conversation = ChatbotConversation.start(7L, 15L);
        ReflectionTestUtils.setField(conversation, "id", CONVERSATION_ID);

        when(messageRepository.findPendingAssistantByIdForUpdateSkipLocked(
                MESSAGE_ID
        ))
                .thenReturn(Optional.of(message));
        when(messageRepository.findByIdForUpdate(MESSAGE_ID))
                .thenReturn(Optional.of(message));
        when(conversationRepository.findById(CONVERSATION_ID))
                .thenReturn(Optional.of(conversation));
    }

    private ChatbotAnswerRequestedEvent event() {
        return new ChatbotAnswerRequestedEvent(
                CONVERSATION_ID, MESSAGE_ID, 15L, "래미안 옥수 리버젠", "교통 어때요?"
        );
    }

    private ChatbotAiAnswerResponse aiResponse(
            String basisType,
            String basisLabel,
            String answer,
            List<ChatbotAiAnswerResponse.Source> sources
    ) {
        return new ChatbotAiAnswerResponse(
                basisType, basisLabel, answer, sources, 0.72, false
        );
    }

    private ChatbotAiAnswerResponse.Source reportSource() {
        return new ChatbotAiAnswerResponse.Source(
                "REPORT", 48L, 48L, "래미안 옥수 리버젠 임장 리포트",
                null, null, "2026-07-25T16:00:00+09:00", null
        );
    }

    @Test
    void b1_워커는_PROCESSING으로_먼저_전이한다() {
        when(aiClient.generateAnswer(any()))
                .thenAnswer(invocation -> {
                    assertThat(message.getStatus())
                            .isEqualTo(ChatbotMessageStatus.PROCESSING);
                    return aiResponse("REPORT", "리포트 기반", ANSWER,
                            List.of(reportSource()));
                });

        writer.generate(event());

        assertThat(message.getStatus())
                .isEqualTo(ChatbotMessageStatus.COMPLETED);
    }

    @Test
    void 답변이_인용한_리포트_ID를_사진_선택에_넘긴다() {
        ChatbotAiAnswerResponse.Source web = new ChatbotAiAnswerResponse.Source(
                "WEB", null, null, "웹 문서", null, "https://example.com", null, null
        );
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("MIXED", "혼합", ANSWER, List.of(reportSource(), web))
        );

        writer.generate(event());

        verify(publicPhotoService).selectRefsJson(15L, "교통 어때요?", List.of(48L));
    }

    @Test
    void 출처_목록에_null이_있어도_답변을_저장한다() {
        List<ChatbotAiAnswerResponse.Source> sources = new ArrayList<>();
        sources.add(reportSource());
        sources.add(null);
        when(aiClient.generateAnswer(any())).thenReturn(aiResponse("REPORT", "리포트 기반", ANSWER, sources));

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.COMPLETED);
        verify(publicPhotoService).selectRefsJson(15L, "교통 어때요?", List.of(48L));
    }

    @Test
    void b2_REPORT_응답을_그대로_저장한다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("REPORT", "리포트 기반", ANSWER, List.of(reportSource()))
        );

        writer.generate(event());

        assertThat(message.getStatus())
                .isEqualTo(ChatbotMessageStatus.COMPLETED);
        assertThat(message.getContent()).isEqualTo(ANSWER);
        assertThat(message.getBasisType()).isEqualTo("REPORT");
        assertThat(message.getBasisLabel()).isEqualTo("리포트 기반");
        assertThat(message.getSourcesJson()).contains("\"reportId\":48");
        assertThat(message.getCompletedAt()).isNotNull();
    }

    @Test
    void b3_WEB_응답을_재판정하지_않고_그대로_저장한다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("WEB", "웹 기반", ANSWER, List.of())
        );

        writer.generate(event());

        assertThat(message.getBasisType()).isEqualTo("WEB");
        assertThat(message.getBasisLabel()).isEqualTo("웹 기반");
    }

    @Test
    void b4_NONE_응답은_basisLabel이_null이다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("NONE", null, "신뢰할 수 있는 자료를 찾지 못했습니다.", List.of())
        );

        writer.generate(event());

        assertThat(message.getBasisType()).isEqualTo("NONE");
        assertThat(message.getBasisLabel()).isNull();
        assertThat(message.getStatus())
                .isEqualTo(ChatbotMessageStatus.COMPLETED);
    }

    @Test
    void b5_AI_타임아웃이면_FAILED와_failReason을_저장한다() {
        when(aiClient.generateAnswer(any()))
                .thenThrow(new ChatbotAiException("AI 서비스에 연결하지 못했습니다."));

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getFailReason()).isNotBlank();
        assertThat(message.getCompletedAt()).isNotNull();
    }

    @Test
    void b6_AI_5xx도_같은_처리를_한다() {
        when(aiClient.generateAnswer(any())).thenThrow(
                new ChatbotAiException("AI 서비스가 HTTP 503을 반환했습니다.")
        );

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
    }

    @Test
    void 복구_중_AI_일시_장애면_PENDING으로_돌려_다음_시도를_기다린다() {
        when(aiClient.generateAnswer(any())).thenThrow(
                new ChatbotAiException(
                        "AI 서비스가 HTTP 503을 반환했습니다.",
                        null,
                        true
                )
        );

        writer.recover(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.PENDING);
        assertThat(message.getUpdatedAt()).isNotNull();
        assertThat(message.getFailReason()).isNull();
        assertThat(message.getCompletedAt()).isNull();
    }

    @Test
    void 복구_중_재시도_불가_오류면_FAILED로_종료한다() {
        when(aiClient.generateAnswer(any())).thenThrow(
                new ChatbotAiException("AI 서비스가 HTTP 400을 반환했습니다.")
        );

        writer.recover(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
    }

    @Test
    void AI_기능_비활성이면_재시도를_권하지_않는_문구로_FAILED를_저장한다() {
        when(aiClient.generateAnswer(any())).thenThrow(new ChatbotAiException(
                "AI 서비스가 HTTP 503(RAG_DISABLED)를 반환했습니다.",
                null,
                false,
                ChatbotAiException.RAG_DISABLED
        ));

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getFailReason())
                .isEqualTo(ChatbotAnswerWriter.UNAVAILABLE_FAIL_REASON)
                .doesNotContain("RAG")
                .doesNotContain("503");
        assertThat(conversation.getLastMessageAt())
                .isEqualTo(message.getCompletedAt());
    }

    @Test
    void 복구_중_AI_기능_비활성이면_PENDING으로_되돌리지_않고_FAILED로_끝낸다() {
        when(aiClient.generateAnswer(any())).thenThrow(new ChatbotAiException(
                "AI 서비스가 HTTP 503(RAG_DISABLED)를 반환했습니다.",
                null,
                false,
                ChatbotAiException.RAG_DISABLED
        ));

        writer.recover(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getFailReason())
                .isEqualTo(ChatbotAnswerWriter.UNAVAILABLE_FAIL_REASON);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"WEB_SEARCH_TIMEOUT", "WEB_SEARCH_UNAVAILABLE"})
    void 복구_중_웹_검색_장애는_PENDING으로_되돌려_반복_호출하지_않고_FAILED로_끝낸다(String code) {
        when(aiClient.generateAnswer(any())).thenThrow(new ChatbotAiException(
                "AI 서비스가 HTTP 502(" + code + ")를 반환했습니다.",
                null,
                true,
                code
        ));

        writer.recover(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getFailReason()).isEqualTo(ChatbotAnswerWriter.WEB_SEARCH_FAIL_REASON);
        verify(aiClient, org.mockito.Mockito.times(1)).generateAnswer(any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"WEB_SEARCH_TIMEOUT", "WEB_SEARCH_UNAVAILABLE"})
    void 웹_검색_장애는_근거_없음이_아니라_재시도_안내_실패로_끝난다(String code) {
        when(aiClient.generateAnswer(any())).thenThrow(new ChatbotAiException(
                "AI 서비스가 HTTP 502(" + code + ")를 반환했습니다.",
                null,
                true,
                code
        ));

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getFailReason())
                .isEqualTo(ChatbotAnswerWriter.WEB_SEARCH_FAIL_REASON)
                .doesNotContain("502")
                .doesNotContain("WEB_SEARCH");
        assertThat(message.getBasisType()).isNull();
        assertThat(conversation.getLastMessageAt()).isEqualTo(message.getCompletedAt());
    }

    @Test
    void 일부_조회가_실패해도_근거_있는_답변은_그대로_저장한다() {
        when(aiClient.generateAnswer(any())).thenReturn(new ChatbotAiAnswerResponse(
                "REPORT", "리포트 기반", ANSWER, List.of(reportSource()), 0.72, false, null,
                List.of(
                        new ChatbotAiAnswerResponse.Retrieval("REPORT", "OK"),
                        new ChatbotAiAnswerResponse.Retrieval("WEB", "TIMEOUT")
                )
        ));

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.COMPLETED);
        assertThat(message.getBasisType()).isEqualTo("REPORT");
        // 저장 필드가 없어 조회 결과는 sources_json·generation_json에 섞지 않는다.
        assertThat(message.getSourcesJson()).doesNotContain("retrievals").doesNotContain("TIMEOUT");
        assertThat(message.getGenerationJson()).isNull();
    }

    @Test
    void 코드가_있는_일시_장애는_기존_일반_문구를_쓴다() {
        when(aiClient.generateAnswer(any())).thenThrow(new ChatbotAiException(
                "AI 서비스가 HTTP 502(PROVIDER_FAILED)를 반환했습니다.",
                null,
                true,
                "PROVIDER_FAILED"
        ));

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getFailReason())
                .isEqualTo(ChatbotAnswerWriter.GENERIC_FAIL_REASON);
    }

    @Test
    void b7_빈_answer는_FAILED로_저장한다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("WEB", "웹 기반", "   ", List.of())
        );

        writer.generate(event());

        // COMPLETED + content NULL 조합은 DB CHECK가 거절한다.
        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getContent()).isNull();
        assertThat(message.getFailReason()).isNotBlank();
    }

    @Test
    void b8_완료_후_lastMessageAt이_완료_시각으로_갱신된다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("REPORT", "리포트 기반", ANSWER, List.of(reportSource()))
        );

        writer.generate(event());

        assertThat(conversation.getLastMessageAt())
                .isEqualTo(message.getCompletedAt());
    }

    @Test
    void b9_failReason에_내부_오류_정보가_들어가지_않는다() {
        when(aiClient.generateAnswer(any())).thenThrow(new ChatbotAiException(
                "AI 서비스가 HTTP 500을 반환했습니다. http://ai:8000/internal/v1/chatbot/answers"
        ));

        writer.generate(event());

        assertThat(message.getFailReason())
                .isEqualTo(ChatbotAnswerWriter.GENERIC_FAIL_REASON)
                .doesNotContain("http")
                .doesNotContain("500")
                .doesNotContain("Exception");
    }

    @Test
    void b10_검증을_통과한_출처를_저장하고_조회_시점을_기록한다() {
        ChatbotAiAnswerResponse.Source web = new ChatbotAiAnswerResponse.Source(
                "WEB", null, null, "래미안 옥수 리버젠 단지 정보",
                null, "https://example.com/a", "2026-07-31T12:00:00+00:00", null
        );
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("WEB", "웹 기반", ANSWER, List.of(reportSource(), web))
        );

        writer.generate(event());

        assertThat(message.getSourcesJson())
                .contains("\"sourceType\":\"REPORT\"")
                .contains("\"sourceType\":\"WEB\"")
                .contains("https://example.com/a")
                .contains("\"retrievedAt\":\"");
    }

    @Test
    void b11_실거래_출처의_상세_화면_조건을_그대로_저장한다() {
        ChatbotAiAnswerResponse.Source transaction = new ChatbotAiAnswerResponse.Source(
                "REAL_ESTATE_TRANSACTION", null, null, "래미안 옥수 리버젠 실거래가",
                "최근 6개월", null, "2026-10-01",
                new ChatbotAiAnswerResponse.TransactionFilter(84.97, "2026-04-30")
        );
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("PUBLIC_DATA", "공공데이터 기반", ANSWER, List.of(transaction))
        );

        writer.generate(event());

        assertThat(message.getSourcesJson())
                .contains("\"transactionFilter\":{\"exclusiveArea\":84.97,\"fromDate\":\"2026-04-30\"}");
    }

    @Test
    void 출처가_모두_검증에서_버려지면_근거_없음으로_저장하고_사진을_고르지_않는다() {
        ChatbotAiAnswerResponse.Source otherApartmentReport = new ChatbotAiAnswerResponse.Source(
                "REPORT", 999L, 999L, "다른 단지 리포트", null, null, null, null
        );
        ChatbotAiAnswerResponse.Source fakeUrl = new ChatbotAiAnswerResponse.Source(
                "WEB", null, null, "가짜 문서", null, "javascript:alert(1)", null, null
        );
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("REPORT", "리포트 기반", ANSWER, List.of(otherApartmentReport, fakeUrl))
        );

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.COMPLETED);
        assertThat(message.getContent()).isEqualTo(ANSWER);
        assertThat(message.getBasisType()).isEqualTo("NONE");
        assertThat(message.getBasisLabel()).isNull();
        assertThat(message.getSourcesJson()).isEqualTo("[]");
        verify(publicPhotoService).selectRefsJson(15L, "교통 어때요?", List.of());
    }

    @Test
    void 일부_출처만_버려지면_근거_판정은_유지하고_남은_출처만_저장한다() {
        ChatbotAiAnswerResponse.Source otherApartmentReport = new ChatbotAiAnswerResponse.Source(
                "REPORT", 999L, 999L, "다른 단지 리포트", null, null, null, null
        );
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("REPORT", "리포트 기반", ANSWER, List.of(reportSource(), otherApartmentReport))
        );

        writer.generate(event());

        assertThat(message.getBasisType()).isEqualTo("REPORT");
        assertThat(message.getBasisLabel()).isEqualTo("리포트 기반");
        assertThat(message.getSourcesJson()).contains("\"reportId\":48").doesNotContain("999");
        verify(publicPhotoService).selectRefsJson(15L, "교통 어때요?", List.of(48L));
    }

    @Test
    void 출처_검증_조회가_실패하면_AI를_다시_부르지_않고_예외로_끝낸다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("REPORT", "리포트 기반", ANSWER, List.of(reportSource()))
        );
        org.mockito.Mockito.doThrow(new org.springframework.dao.QueryTimeoutException("timeout"))
                .when(referenceRepository).findDoneReportIds(any(), any());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> writer.generate(event()))
                .isInstanceOf(org.springframework.dao.QueryTimeoutException.class);

        // 워커가 이 예외를 받아 markFailed로 FAILED를 남긴다(ChatbotAnswerWorker). 재시도·재호출은 없다.
        verify(aiClient, org.mockito.Mockito.times(1)).generateAnswer(any());
        assertThat(message.getStatus()).isNotEqualTo(ChatbotMessageStatus.COMPLETED);
    }

    @Test
    void 메시지가_없으면_조용히_끝낸다() {
        when(messageRepository.findPendingAssistantByIdForUpdateSkipLocked(
                MESSAGE_ID
        ))
                .thenReturn(Optional.empty());

        writer.generate(event());

        assertThat(message.getStatus())
                .isEqualTo(ChatbotMessageStatus.PENDING);
    }

    @Test
    void 완료된_메시지는_늦은_실패_처리가_덮어쓰지_않는다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("REPORT", "리포트 기반", ANSWER, List.of())
        );
        writer.generate(event());

        writer.markFailed(MESSAGE_ID);

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.COMPLETED);
        assertThat(message.getContent()).isEqualTo(ANSWER);
    }

    @Test
    void p1_장소_질문_답변에는_내_위치_기준_검색_결과를_붙인다() {
        com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin point =
                new com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin(7L, 37.5, 127.0);
        ChatbotAnswerRequestedEvent placeEvent = new ChatbotAnswerRequestedEvent(
                CONVERSATION_ID, MESSAGE_ID, 15L, "래미안 옥수 리버젠", "근처 편의점 있어?", point
        );
        when(aiClient.generateAnswer(any()))
                .thenReturn(aiResponse("WEB", "웹 기반", ANSWER, List.of()));
        when(placeAnswerService.searchJson(
                org.mockito.ArgumentMatchers.eq(15L),
                org.mockito.ArgumentMatchers.eq("근처 편의점 있어?"),
                org.mockito.ArgumentMatchers.eq(point),
                any()
        )).thenReturn("{\"status\":\"FOUND\"}");

        writer.generate(placeEvent);

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.COMPLETED);
        assertThat(message.getPlacesJson()).isEqualTo("{\"status\":\"FOUND\"}");
    }

    @Test
    void p2_AI_답변이_실패하면_장소를_검색하지_않고_넘겨받은_위치는_버린_것으로_남긴다() {
        com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin point =
                new com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin(7L, 37.5, 127.0);
        when(aiClient.generateAnswer(any())).thenThrow(new IllegalStateException("down"));

        writer.generate(new ChatbotAnswerRequestedEvent(
                CONVERSATION_ID, MESSAGE_ID, 15L, "래미안 옥수 리버젠", "근처 편의점 있어?", point
        ));

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        assertThat(message.getPlacesJson()).isNull();
        verify(placeAnswerService).recordDiscardedLocation(point);
        verify(placeAnswerService, org.mockito.Mockito.never()).searchJson(any(), any(), any(), any());
    }

    @Test
    void p3_빈_답변으로_실패해도_넘겨받은_위치는_버린_것으로_남긴다() {
        com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin point =
                new com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin(7L, 37.5, 127.0);
        when(aiClient.generateAnswer(any()))
                .thenReturn(aiResponse("WEB", "웹 기반", " ", List.of()));

        writer.generate(new ChatbotAnswerRequestedEvent(
                CONVERSATION_ID, MESSAGE_ID, 15L, "래미안 옥수 리버젠", "근처 편의점 있어?", point
        ));

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.FAILED);
        verify(placeAnswerService).recordDiscardedLocation(point);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void AI014_금칙어가_있는_AI_답변은_원문을_저장하지_않고_기본_안내로_대체하며_FILTERED로_남긴다(CapturedOutput output) {
        when(aiClient.generateAnswer(any())).thenReturn(new ChatbotAiAnswerResponse(
                "REPORT", "리포트 기반", "자세한 건 https://open.kakao.com/o/abc 방에서", List.of(reportSource()),
                0.72, false,
                new ChatbotAiAnswerResponse.Generation("LLM", "gms", "alias", "v1", "p1")
        ));

        writer.generate(event());

        assertThat(message.getStatus()).isEqualTo(ChatbotMessageStatus.COMPLETED);
        assertThat(message.getContent()).isEqualTo(ChatbotAnswerWriter.FILTERED_ANSWER)
                .doesNotContain("open.kakao.com");
        assertThat(message.getBasisType()).isEqualTo("NONE");
        assertThat(message.getSourcesJson()).isEqualTo("[]");
        assertThat(message.getGenerationJson())
                .contains("\"mode\":\"FILTERED\"")
                .contains("\"filteredFrom\":\"LLM\"")
                .doesNotContain("open.kakao.com", "방에서");
        verify(publicPhotoService, never()).selectRefsJson(any(), any(), any());
        verify(placeAnswerService).searchJson(any(), any(), any(), any());
        assertThat(conversation.getLastMessageAt()).isEqualTo(message.getCompletedAt());
        // 로그에는 메시지 ID와 사유 코드만 남고 답변 원문은 남지 않는다.
        assertThat(output.getAll()).contains("SPAM_LINK").doesNotContain("open.kakao.com");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void AI014_웹_출처_제목에_금칙어가_있으면_그_출처만_빼고_답변은_그대로다(CapturedOutput output) {
        ChatbotAiAnswerResponse.Source badWeb = new ChatbotAiAnswerResponse.Source(
                "WEB", null, null, "토토사이트 추천 모음", null, "https://example.com/a", null, null
        );
        ChatbotAiAnswerResponse.Source goodWeb = new ChatbotAiAnswerResponse.Source(
                "WEB", null, null, "옥수역 교통 안내", null, "https://example.com/b", null, null
        );
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("MIXED", "혼합", ANSWER, List.of(reportSource(), badWeb, goodWeb))
        );

        writer.generate(event());

        assertThat(message.getContent()).isEqualTo(ANSWER);
        assertThat(message.getBasisType()).isEqualTo("MIXED");
        assertThat(message.getSourcesJson()).contains("옥수역 교통 안내").doesNotContain("토토사이트");
        assertThat(output.getAll()).doesNotContain("토토사이트");
    }

    @Test
    void AI014_웹_출처가_모두_금칙어로_빠지면_근거_없음으로_저장한다() {
        ChatbotAiAnswerResponse.Source badWeb = new ChatbotAiAnswerResponse.Source(
                "WEB", null, null, "사설토토 정보", null, "https://example.com/a", null, null
        );
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("WEB", "웹 기반", ANSWER, List.of(badWeb))
        );

        writer.generate(event());

        assertThat(message.getContent()).isEqualTo(ANSWER);
        assertThat(message.getBasisType()).isEqualTo("NONE");
        assertThat(message.getSourcesJson()).isEqualTo("[]");
    }

    @Test
    void AI014_금칙어가_없는_AI_답변은_그대로_저장한다() {
        when(aiClient.generateAnswer(any())).thenReturn(
                aiResponse("REPORT", "리포트 기반", ANSWER, List.of(reportSource()))
        );

        writer.generate(event());

        assertThat(message.getContent()).isEqualTo(ANSWER);
        assertThat(message.getBasisType()).isEqualTo("REPORT");
    }
}
