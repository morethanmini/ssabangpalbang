package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotConversation;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessage;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessageRole;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessageStatus;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotConversationRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotMessageRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotSourceReferenceRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatbotMessageServiceTest {

    private static final Long APARTMENT_ID = 15L;
    private static final Long CONVERSATION_ID = 41L;
    private static final Long MEMBER_ID = 7L;
    private static final Instant NOW = Instant.parse("2026-07-25T07:05:00Z");

    @Mock
    private ChatbotConversationRepository conversationRepository;
    @Mock
    private ChatbotMessageRepository messageRepository;
    @Mock
    private ApartmentRepository apartmentRepository;
    @Mock
    private ChatbotPublicPhotoService publicPhotoService;

    @Mock
    private ChatbotSourceReferenceRepository sourceReferenceRepository;

    private ChatbotMessageService service;

    @BeforeEach
    void setUp() {
        service = new ChatbotMessageService(
                conversationRepository,
                messageRepository,
                apartmentRepository,
                new ObjectMapper(),
                publicPhotoService,
                sourceReferenceRepository,
                new ChatbotPlaceAnswerService(null, null, apartmentRepository, new ObjectMapper(), null, null, null),
                new ChatbotAiGenerationResolver(new ObjectMapper())
        );
        // 기본: 단지 15에서 지금 볼 수 있는 완료 리포트는 48뿐이다.
        lenient().when(sourceReferenceRepository.findDoneReportIds(any(), any())).thenAnswer(invocation -> {
            java.util.Collection<Long> ids = invocation.getArgument(1);
            return ids.contains(48L) ? Set.of(48L) : Set.of();
        });
    }

    @Test
    void 저장_뒤_볼_수_없게_된_리포트_출처와_안전하지_않은_옛_웹_주소는_이력에서_뺀다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "REPORT"
        );
        ReflectionTestUtils.setField(message, "sourcesJson", """
                [{"sourceType":"REPORT","sourceId":77,"reportId":77,"title":"삭제된 스터디 리포트"},
                 {"sourceType":"REPORT","sourceId":48,"reportId":48,"title":"임장 리포트"},
                 {"sourceType":"WEB","title":"옛 행","url":"javascript:alert(1)"},
                 {"sourceType":"WEB","title":"정상","url":"https://example.com/s?q=a|b"},
                 {"sourceType":"REAL_ESTATE_TRANSACTION","title":"실거래","sourceAt":"2026-10-01"}]
                """);
        givenPage(List.of(message), false, null);

        List<ChatbotMessageListResponse.SourceBody> sources =
                getMessages(null, 20).content().get(0).sources();

        assertThat(sources).extracting(ChatbotMessageListResponse.SourceBody::title)
                .containsExactly("임장 리포트", "정상", "실거래");
        // 답변 본문과 근거 판정은 저장된 그대로다.
        assertThat(getMessages(null, 20).content().get(0).basisType()).isEqualTo("REPORT");
    }

    @Test
    void 이력의_assistant_메시지에는_저장된_생성_방식으로_AI_생성_표시를_싣고_사용자_질문에는_싣지_않는다() {
        ChatbotMessage question = message(
                1L, ChatbotMessageRole.USER,
                ChatbotMessageStatus.COMPLETED, "질문", null
        );
        ChatbotMessage answer = message(
                2L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "NONE"
        );
        ReflectionTestUtils.setField(answer, "generationJson",
                "{\"mode\":\"LLM\",\"provider\":\"p\",\"modelName\":\"m\",\"promptVersion\":\"v\"}");
        givenPage(List.of(question, answer), false, null);

        List<ChatbotMessageListResponse.MessageBody> content = getMessages(null, 20).content();

        assertThat(content.get(0).aiGeneration()).isNull();
        assertThat(content.get(1).aiGeneration().state().name()).isEqualTo("AI_GENERATED");
        assertThat(content.get(1).aiGeneration().aiCall().name()).isEqualTo("CALLED");
    }

    @Test
    void 이력의_옛_행도_저장_규칙으로_다시_거르고_유형에_맞지_않는_필드는_비운다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "REPORT"
        );
        ReflectionTestUtils.setField(message, "sourcesJson", """
                [{"sourceType":"report","sourceId":48,"reportId":48,"title":"소문자 유형"},
                 {"sourceType":"ARTICLE","title":"모르는 유형","url":"javascript:alert(1)"},
                 {"sourceType":"REPORT","sourceId":99,"reportId":48,"title":"ID 불일치"},
                 {"sourceType":"REPORT","sourceId":48,"reportId":48,"title":"숨은\\u202E문자"},
                 {"sourceType":"REPORT","sourceId":48,"reportId":48,"title":"정상 리포트","url":"https://evil.example.com"},
                 {"sourceType":"REAL_ESTATE_TRANSACTION","sourceId":7,"reportId":48,"title":"실거래",
                  "url":"https://example.com","transactionFilter":{"exclusiveArea":84.97,"fromDate":"2026-04-30"}}]
                """);
        givenPage(List.of(message), false, null);

        List<ChatbotMessageListResponse.SourceBody> sources =
                getMessages(null, 20).content().get(0).sources();

        // 숨은 문자(U+202E)는 지우고 출처는 남긴다.
        assertThat(sources).extracting(ChatbotMessageListResponse.SourceBody::title)
                .containsExactly("숨은문자", "정상 리포트", "실거래");
        assertThat(sources.get(1).url()).isNull();
        assertThat(sources.get(1).referenceId()).isEqualTo("48");
        assertThat(sources.get(2).sourceId()).isNull();
        assertThat(sources.get(2).reportId()).isNull();
        assertThat(sources.get(2).url()).isNull();
        assertThat(sources.get(2).transactionFilter().exclusiveArea()).isEqualTo(84.97);
    }

    @Test
    void 장소_질문_답변은_저장된_카카오_장소와_기준점을_그대로_돌려주고_지도_주소는_카카오맵만_남긴다() {
        ChatbotMessage answer = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "WEB"
        );
        ReflectionTestUtils.setField(answer, "placesJson", """
                {"status":"FOUND","reason":null,"retryable":false,"facilityType":"CONVENIENCE_STORE",
                 "facilityLabel":"편의점","locationBasis":"CURRENT_LOCATION","radiusMeters":2000,
                 "provider":"KAKAO_LOCAL","retrievedAt":"2026-11-09T16:00:00+09:00","notice":null,
                 "places":[{"placeId":"26338954","name":"GS25 옥수점","category":"가정,생활 > 편의점 > GS25",
                   "address":"서울 성동구 독서당로 1","latitude":37.54,"longitude":127.01,"distanceMeters":120,
                   "placeUrl":"http://place.map.kakao.com/26338954"},
                  {"placeId":"2","name":"다른 곳","category":"편의점","address":null,"latitude":37.5,
                   "longitude":127.0,"distanceMeters":300,"placeUrl":"https://evil.example.com/2"}]}
                """);
        ChatbotMessage failed = message(
                2L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.FAILED, null, null
        );
        ReflectionTestUtils.setField(failed, "placesJson", "{\"status\":\"FOUND\",\"places\":[]}");
        ChatbotMessage broken = message(
                3L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "WEB"
        );
        ReflectionTestUtils.setField(broken, "placesJson", "{not json");
        givenPage(List.of(answer, failed, broken), false, null);

        List<ChatbotMessageListResponse.MessageBody> content = getMessages(null, 20).content();
        ChatbotMessageListResponse.PlaceSearchBody places = content.get(0).placeSearch();

        assertThat(places.status()).isEqualTo("FOUND");
        assertThat(places.locationBasis()).isEqualTo("CURRENT_LOCATION");
        assertThat(places.retrievedAt()).isEqualTo("2026-11-09T16:00:00+09:00");
        assertThat(places.places()).extracting(ChatbotMessageListResponse.PlaceBody::placeId)
                .containsExactly("26338954", "2");
        assertThat(places.places().get(0).name()).isEqualTo("GS25 옥수점");
        assertThat(places.places().get(0).latitude()).isEqualTo(37.54);
        assertThat(places.places().get(0).placeUrl()).isEqualTo("https://place.map.kakao.com/26338954");
        assertThat(places.places().get(1).placeUrl()).isNull();
        assertThat(content.get(1).placeSearch()).isNull();
        assertThat(content.get(2).placeSearch()).isNull();
    }

    @Test
    void 검증_이전에_저장된_긴_출처_목록은_20건까지만_본다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "WEB"
        );
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < 30; i++) {
            json.append(i == 0 ? "" : ",")
                    .append("{\"sourceType\":\"WEB\",\"title\":\"t").append(i)
                    .append("\",\"url\":\"https://example.com/").append(i).append("\"}");
        }
        ReflectionTestUtils.setField(message, "sourcesJson", json.append("]").toString());
        givenPage(List.of(message), false, null);

        assertThat(getMessages(null, 20).content().get(0).sources()).hasSize(20);
    }

    @Test
    void 이력_한_페이지의_리포트_출처는_한_번에_확인한다() {
        ChatbotMessage first = message(1L, ChatbotMessageRole.ASSISTANT, ChatbotMessageStatus.COMPLETED, "답1", "REPORT");
        ChatbotMessage second = message(2L, ChatbotMessageRole.ASSISTANT, ChatbotMessageStatus.COMPLETED, "답2", "REPORT");
        ReflectionTestUtils.setField(first, "sourcesJson",
                "[{\"sourceType\":\"REPORT\",\"sourceId\":48,\"reportId\":48,\"title\":\"a\"}]");
        ReflectionTestUtils.setField(second, "sourcesJson",
                "[{\"sourceType\":\"REPORT\",\"sourceId\":49,\"reportId\":49,\"title\":\"b\"},"
                        + "{\"sourceType\":\"REPORT\",\"sourceId\":48,\"reportId\":48,\"title\":\"c\"}]");
        givenPage(List.of(first, second), false, null);

        getMessages(null, 20);

        verify(sourceReferenceRepository, times(1)).findDoneReportIds(eq(APARTMENT_ID), any());
    }

    @Test
    void P1_메시지가_size보다_적으면_다음_페이지가_없다() {
        givenPage(messages(1, 5), false, null);

        ChatbotMessageListResponse response = getMessages(null, 20);

        assertThat(response.content()).hasSize(5);
        assertThat(response.hasNext()).isFalse();
        assertThat(response.nextCursor()).isNull();
    }

    @Test
    void P2_size보다_한_건_더_조회하고_size개로_자른다() {
        givenPage(messages(1, 21), false, null);
        ArgumentCaptor<Pageable> pageableCaptor =
                ArgumentCaptor.forClass(Pageable.class);

        ChatbotMessageListResponse response = getMessages(null, 20);

        assertThat(response.content()).hasSize(20);
        assertThat(response.hasNext()).isTrue();
        assertThat(response.nextCursor()).isEqualTo(20L);
        verify(messageRepository).findPage(
                eq(CONVERSATION_ID),
                eq(null),
                pageableCaptor.capture()
        );
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(21);
    }

    @Test
    void P3_nextCursor_재조회는_첫_페이지와_겹치지_않는다() {
        givenConversationAndApartment();
        when(messageRepository.findPage(
                eq(CONVERSATION_ID),
                eq(null),
                any(Pageable.class)
        )).thenReturn(messages(1, 21));
        when(messageRepository.findPage(
                eq(CONVERSATION_ID),
                eq(20L),
                any(Pageable.class)
        )).thenReturn(messages(21, 25));
        when(messageRepository.existsInProgress(CONVERSATION_ID))
                .thenReturn(false);

        ChatbotMessageListResponse first = getMessages(null, 20);
        ChatbotMessageListResponse second = getMessages(
                first.nextCursor(),
                20
        );

        assertThat(second.content()).hasSize(5);
        assertThat(second.hasNext()).isFalse();
        assertThat(second.nextCursor()).isNull();
        Set<Long> firstIds = new HashSet<>(first.content().stream()
                .map(ChatbotMessageListResponse.MessageBody::messageId)
                .toList());
        assertThat(second.content())
                .extracting(ChatbotMessageListResponse.MessageBody::messageId)
                .noneMatch(firstIds::contains);
    }

    @Test
    void P4_메시지가_size와_같으면_다음_페이지가_없다() {
        givenPage(messages(1, 20), false, null);

        ChatbotMessageListResponse response = getMessages(null, 20);

        assertThat(response.content()).hasSize(20);
        assertThat(response.hasNext()).isFalse();
        assertThat(response.nextCursor()).isNull();
    }

    @Test
    void P5_cursor는_Repository에_전달되고_cursor보다_큰_ID만_반환한다() {
        givenPage(messages(6, 8), false, 5L);

        ChatbotMessageListResponse response = getMessages(5L, 20);

        verify(messageRepository).findPage(
                eq(CONVERSATION_ID),
                eq(5L),
                any(Pageable.class)
        );
        assertThat(response.content())
                .extracting(ChatbotMessageListResponse.MessageBody::messageId)
                .containsExactly(6L, 7L, 8L);
    }

    /** S15P31F104-51: 사진 참조가 있는 답변만 확인을 요청하고, 확인된 사진은 그 답변에만 붙는다. */
    @Test
    void 사진_참조가_있는_답변에만_조회_시점에_확인된_사진을_붙인다() {
        ChatbotMessage question = message(1L, ChatbotMessageRole.USER, ChatbotMessageStatus.COMPLETED, "주차장 사진", null);
        ChatbotMessage withPhoto = message(2L, ChatbotMessageRole.ASSISTANT, ChatbotMessageStatus.COMPLETED, "답변", null);
        ChatbotMessage revoked = message(3L, ChatbotMessageRole.ASSISTANT, ChatbotMessageStatus.COMPLETED, "답변", null);
        withPhoto.attachPhotoRefs("[{\"derivativeId\":31,\"category\":\"주차\"}]");
        revoked.attachPhotoRefs("[{\"derivativeId\":32,\"category\":\"주차\"}]");
        givenPage(List.of(question, withPhoto, revoked), false, null);
        ChatbotMessageListResponse.PhotoBody body = new ChatbotMessageListResponse.PhotoBody(
                31L, "https://media.test/copy/9", NOW, "주차", 5L, APARTMENT_ID, null, "주차 임장 사진");
        when(publicPhotoService.resolveAll(APARTMENT_ID, java.util.Map.of(
                2L, "[{\"derivativeId\":31,\"category\":\"주차\"}]",
                3L, "[{\"derivativeId\":32,\"category\":\"주차\"}]"
        ))).thenReturn(java.util.Map.of(2L, List.of(body), 3L, List.of()));

        ChatbotMessageListResponse response = getMessages(null, 20);

        assertThat(response.content()).extracting(ChatbotMessageListResponse.MessageBody::photos)
                .containsExactly(List.of(), List.of(body), List.of());
    }

    @Test
    void 이력이_없으면_빈_배열을_반환한다() {
        givenPage(List.of(), false, null);

        ChatbotMessageListResponse response = getMessages(null, 20);

        assertThat(response.content()).isEmpty();
        assertThat(response.hasNext()).isFalse();
    }

    @Test
    void 메시지는_ID_오름차순_조회_결과를_그대로_반환한다() {
        givenPage(messages(3, 5), false, null);

        ChatbotMessageListResponse response = getMessages(null, 20);

        assertThat(response.content())
                .extracting(ChatbotMessageListResponse.MessageBody::messageId)
                .containsExactly(3L, 4L, 5L);
    }

    @Test
    void 진행_중_메시지가_있으면_hasResponseInProgress가_true다() {
        givenPage(List.of(message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.PENDING, null, null
        )), true, null);

        assertThat(getMessages(null, 20).hasResponseInProgress()).isTrue();
    }

    @Test
    void 모두_완료면_hasResponseInProgress가_false다() {
        givenPage(messages(1, 2), false, null);

        assertThat(getMessages(null, 20).hasResponseInProgress()).isFalse();
    }

    @Test
    void PROCESSING_AI_메시지는_null_content와_상태를_유지한다() {
        givenPage(List.of(message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.PROCESSING, null, null
        )), true, null);

        ChatbotMessageListResponse.MessageBody body =
                getMessages(null, 20).content().get(0);

        assertThat(body.content()).isNull();
        assertThat(body.status()).isEqualTo("PROCESSING");
    }

    @Test
    void FAILED_메시지만_retryable이다() {
        ChatbotMessage failed = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.FAILED, null, null
        );
        ReflectionTestUtils.setField(failed, "failReason", "일시 오류");
        givenPage(List.of(failed), false, null);

        ChatbotMessageListResponse.MessageBody body =
                getMessages(null, 20).content().get(0);

        assertThat(body.failReason()).isEqualTo("일시 오류");
        assertThat(body.retryable()).isTrue();
    }

    @Test
    void COMPLETED_메시지는_retryable이_false다() {
        givenPage(messages(1, 1), false, null);

        assertThat(getMessages(null, 20).content().get(0).retryable())
                .isFalse();
    }

    @Test
    void basisType이_null이면_NONE으로_반환한다() {
        givenPage(List.of(message(
                1L, ChatbotMessageRole.USER,
                ChatbotMessageStatus.COMPLETED, "질문", null
        )), false, null);

        ChatbotMessageListResponse.MessageBody body =
                getMessages(null, 20).content().get(0);

        assertThat(body.basisType()).isEqualTo("NONE");
        assertThat(body.basisLabel()).isNull();
    }

    @Test
    void 근거_상태는_완료_근거유형_실패에서_파생한다() {
        givenPage(List.of(
                message(3L, ChatbotMessageRole.ASSISTANT,
                        ChatbotMessageStatus.COMPLETED, "a", "MIXED"),
                message(2L, ChatbotMessageRole.ASSISTANT,
                        ChatbotMessageStatus.COMPLETED, "b", "NONE"),
                message(1L, ChatbotMessageRole.ASSISTANT,
                        ChatbotMessageStatus.FAILED, null, null)
        ), false, null);

        var content = getMessages(null, 20).content();

        assertThat(content.get(0).evidenceStatus()).isEqualTo("GROUNDED");
        assertThat(content.get(0).basisType()).isEqualTo("MIXED");
        assertThat(content.get(1).evidenceStatus()).isEqualTo("NO_EVIDENCE");
        assertThat(content.get(2).evidenceStatus()).isEqualTo("UPSTREAM_ERROR");
    }

    @Test
    void sourcesJson이_null이면_빈_배열이다() {
        givenPage(messages(1, 1), false, null);

        assertThat(getMessages(null, 20).content().get(0).sources())
                .isEmpty();
    }

    @Test
    void sourcesJson을_정본_필드로_역직렬화한다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "REPORT"
        );
        ReflectionTestUtils.setField(message, "sourcesJson", """
                [{"sourceType":"REPORT","sourceId":48,"reportId":48,
                  "title":"임장 리포트","sectionLabel":"교통","url":null}]
                """);
        givenPage(List.of(message), false, null);

        ChatbotMessageListResponse.SourceBody source =
                getMessages(null, 20).content().get(0).sources().get(0);

        assertThat(source.sourceType()).isEqualTo("REPORT");
        assertThat(source.sourceId()).isEqualTo(48L);
        assertThat(source.sectionLabel()).isEqualTo("교통");
    }

    @Test
    void sourcesJson의_sourceAt을_기준_시점_observedAt으로_돌려준다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "WEB"
        );
        ReflectionTestUtils.setField(message, "sourcesJson", """
                [{"sourceType":"WEB","sourceId":null,"reportId":null,
                  "title":"공개 자료","sectionLabel":null,"url":"https://example.com/a",
                  "sourceAt":"2026-10-01"},
                 {"sourceType":"REPORT","sourceId":48,"reportId":48,
                  "title":"임장 리포트","sectionLabel":"교통","url":null,
                  "sourceAt":"2026-09-30T10:15:00+09:00"}]
                """);
        givenPage(List.of(message), false, null);

        List<ChatbotMessageListResponse.SourceBody> sources =
                getMessages(null, 20).content().get(0).sources();

        assertThat(sources).extracting(ChatbotMessageListResponse.SourceBody::observedAt)
                .containsExactly("2026-10-01", "2026-09-30T10:15:00+09:00");
        // 기존 필드 값은 그대로다.
        assertThat(sources.get(0).sourceType()).isEqualTo("WEB");
        assertThat(sources.get(0).url()).isEqualTo("https://example.com/a");
        assertThat(sources.get(1).sourceId()).isEqualTo(48L);
        assertThat(sources.get(1).sectionLabel()).isEqualTo("교통");
    }

    @Test
    void contractVersion은_assistant에만_있고_retrievedAt은_sourcesJson_값을_그대로_준다() {
        ChatbotMessage assistant = message(
                2L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "WEB"
        );
        ReflectionTestUtils.setField(assistant, "sourcesJson", """
                [{"sourceType":"WEB","title":"공개 자료","url":"https://example.com/a",
                  "retrievedAt":"2026-10-23T09:00:00+09:00"},
                 {"sourceType":"WEB","title":"이전 행","url":"https://example.com/b"}]
                """);
        ChatbotMessage user = message(
                1L, ChatbotMessageRole.USER,
                ChatbotMessageStatus.COMPLETED, "질문", null
        );
        givenPage(List.of(assistant, user), false, null);

        var content = getMessages(null, 20).content();

        assertThat(content.get(0).contractVersion()).isEqualTo("2");
        assertThat(content.get(1).contractVersion()).isNull();
        assertThat(content.get(0).sources())
                .extracting(ChatbotMessageListResponse.SourceBody::retrievedAt)
                .containsExactly("2026-10-23T09:00:00+09:00", null);
    }

    @Test
    void 실거래_출처는_상세_화면_조건_transactionFilter를_그대로_준다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "PUBLIC_DATA"
        );
        ReflectionTestUtils.setField(message, "sourcesJson", """
                [{"sourceType":"REAL_ESTATE_TRANSACTION","sourceId":null,"reportId":null,
                  "title":"실거래가","sectionLabel":"최근 6개월","url":null,
                  "sourceAt":"2026-10-01",
                  "transactionFilter":{"exclusiveArea":84.97,"fromDate":"2026-04-30"}},
                 {"sourceType":"REPORT","sourceId":48,"reportId":48,"title":"임장 리포트"}]
                """);
        givenPage(List.of(message), false, null);

        List<ChatbotMessageListResponse.SourceBody> sources =
                getMessages(null, 20).content().get(0).sources();

        assertThat(sources.get(0).transactionFilter())
                .isEqualTo(new ChatbotMessageListResponse.TransactionFilterBody(84.97, "2026-04-30"));
        assertThat(sources.get(0).referenceId()).isNull();
        assertThat(sources.get(1).transactionFilter()).isNull();
    }

    @Test
    void sourceAt이_없거나_이전에_저장된_행은_observedAt이_null이다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "REPORT"
        );
        ReflectionTestUtils.setField(message, "sourcesJson", """
                [{"sourceType":"REPORT","sourceId":48,"reportId":48,
                  "title":"임장 리포트","sectionLabel":"교통","url":null},
                 {"sourceType":"WEB","title":"공개 자료","url":"https://example.com/b",
                  "sourceAt":null}]
                """);
        givenPage(List.of(message), false, null);

        List<ChatbotMessageListResponse.SourceBody> sources =
                getMessages(null, 20).content().get(0).sources();

        assertThat(sources).hasSize(2);
        assertThat(sources).extracting(ChatbotMessageListResponse.SourceBody::observedAt)
                .containsOnlyNulls();
    }

    @Test
    void 깨진_sourcesJson은_예외_없이_빈_배열로_대체한다() {
        ChatbotMessage message = message(
                1L, ChatbotMessageRole.ASSISTANT,
                ChatbotMessageStatus.COMPLETED, "답변", "REPORT"
        );
        ReflectionTestUtils.setField(message, "sourcesJson", "{broken");
        givenPage(List.of(message), false, null);

        assertThatCode(() -> getMessages(null, 20)).doesNotThrowAnyException();
        assertThat(getMessages(null, 20).content().get(0).sources()).isEmpty();
    }

    @Test
    void lastMessageAt은_대화의_값을_서울_시각으로_반환한다() {
        givenPage(List.of(), false, null);

        assertThat(getMessages(null, 20).lastMessageAt())
                .isEqualTo("2026-07-25T16:05+09:00");
    }

    @Test
    void 대화가_없으면_CHATBOT_CONVERSATION_NOT_FOUND다() {
        when(conversationRepository.findById(CONVERSATION_ID))
                .thenReturn(Optional.empty());

        assertBusinessException(
                ErrorCode.CHATBOT_CONVERSATION_NOT_FOUND,
                () -> getMessages(null, 20)
        );
    }

    @Test
    void 다른_회원의_대화면_ACCESS_DENIED다() {
        when(conversationRepository.findById(CONVERSATION_ID))
                .thenReturn(Optional.of(conversation(99L, APARTMENT_ID)));

        assertBusinessException(
                ErrorCode.CHATBOT_CONVERSATION_ACCESS_DENIED,
                () -> getMessages(null, 20)
        );
    }

    @Test
    void 다른_아파트_경로면_CHATBOT_APARTMENT_MISMATCH다() {
        when(conversationRepository.findById(CONVERSATION_ID))
                .thenReturn(Optional.of(conversation(MEMBER_ID, 99L)));

        assertBusinessException(
                ErrorCode.CHATBOT_APARTMENT_MISMATCH,
                () -> getMessages(null, 20)
        );
    }

    @Test
    void 남의_대화이면서_아파트도_다르면_소유권을_먼저_검증한다() {
        when(conversationRepository.findById(CONVERSATION_ID))
                .thenReturn(Optional.of(conversation(99L, 99L)));

        assertBusinessException(
                ErrorCode.CHATBOT_CONVERSATION_ACCESS_DENIED,
                () -> getMessages(null, 20)
        );
        verify(apartmentRepository, never()).findById(any());
    }

    @Test
    void 아파트가_없으면_APARTMENT_NOT_FOUND다() {
        when(conversationRepository.findById(CONVERSATION_ID))
                .thenReturn(Optional.of(conversation(MEMBER_ID, APARTMENT_ID)));
        when(apartmentRepository.findById(APARTMENT_ID))
                .thenReturn(Optional.empty());

        assertBusinessException(
                ErrorCode.APARTMENT_NOT_FOUND,
                () -> getMessages(null, 20)
        );
    }

    private ChatbotMessageListResponse getMessages(Long cursor, int size) {
        return service.getMessages(
                APARTMENT_ID,
                CONVERSATION_ID,
                MEMBER_ID,
                cursor,
                size
        );
    }

    private void givenPage(
            List<ChatbotMessage> messages,
            boolean inProgress,
            Long cursor
    ) {
        givenConversationAndApartment();
        when(messageRepository.findPage(
                eq(CONVERSATION_ID),
                eq(cursor),
                any(Pageable.class)
        )).thenReturn(messages);
        when(messageRepository.existsInProgress(CONVERSATION_ID))
                .thenReturn(inProgress);
    }

    private void givenConversationAndApartment() {
        when(conversationRepository.findById(CONVERSATION_ID))
                .thenReturn(Optional.of(conversation(
                        MEMBER_ID,
                        APARTMENT_ID
                )));
        when(apartmentRepository.findById(APARTMENT_ID))
                .thenReturn(Optional.of(apartment()));
    }

    private ChatbotConversation conversation(Long memberId, Long apartmentId) {
        ChatbotConversation conversation = ChatbotConversation.start(
                memberId,
                apartmentId
        );
        ReflectionTestUtils.setField(
                conversation,
                "id",
                CONVERSATION_ID
        );
        ReflectionTestUtils.setField(conversation, "lastMessageAt", NOW);
        return conversation;
    }

    private Apartment apartment() {
        Apartment apartment = Apartment.create(
                "A15", "래미안", "주소", "11200", "성동구", "옥수동",
                "1120011300", 127.0, 37.0, 1000, "2016-11", 1200
        );
        ReflectionTestUtils.setField(apartment, "id", APARTMENT_ID);
        return apartment;
    }

    private List<ChatbotMessage> messages(int startId, int endId) {
        List<ChatbotMessage> result = new ArrayList<>();
        for (long id = startId; id <= endId; id++) {
            result.add(message(
                    id,
                    ChatbotMessageRole.USER,
                    ChatbotMessageStatus.COMPLETED,
                    "질문 " + id,
                    null
            ));
        }
        return result;
    }

    private ChatbotMessage message(
            Long id,
            ChatbotMessageRole role,
            ChatbotMessageStatus status,
            String content,
            String basisType
    ) {
        ChatbotMessage message = BeanUtils.instantiateClass(
                ChatbotMessage.class
        );
        ReflectionTestUtils.setField(message, "id", id);
        ReflectionTestUtils.setField(
                message,
                "conversationId",
                CONVERSATION_ID
        );
        ReflectionTestUtils.setField(message, "role", role);
        ReflectionTestUtils.setField(message, "status", status);
        ReflectionTestUtils.setField(message, "content", content);
        ReflectionTestUtils.setField(message, "basisType", basisType);
        ReflectionTestUtils.setField(message, "createdAt", NOW.plusSeconds(id));
        if (status == ChatbotMessageStatus.COMPLETED) {
            ReflectionTestUtils.setField(
                    message,
                    "completedAt",
                    NOW.plusSeconds(id)
            );
        }
        return message;
    }

    private void assertBusinessException(
            ErrorCode errorCode,
            Runnable invocation
    ) {
        assertThatThrownBy(invocation::run)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(errorCode)
                );
    }
}
