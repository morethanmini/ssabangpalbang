package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse.Source;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse.TransactionFilter;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotSourceReferenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** BE-001 근거 계약 v2 「서버 출처 검증」: LLM·AI가 만든 출처를 서버가 한 번 더 거른다. */
class ChatbotSourceValidatorTest {

    private static final Long APARTMENT_ID = 15L;
    /** 2026-11-05T08:30:15.123Z = 서울 17:30:15 */
    private static final Instant RECEIVED = Instant.parse("2026-11-05T08:30:15.123Z");
    private static final String RECEIVED_SEOUL = "2026-11-05T17:30:15+09:00";

    private ChatbotSourceReferenceRepository repository;
    private ChatbotSourceValidator validator;

    @BeforeEach
    void setUp() {
        repository = mock(ChatbotSourceReferenceRepository.class);
        // 단지 15의 완료 리포트는 48, 49다.
        when(repository.findDoneReportIds(eq(APARTMENT_ID), any())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(1);
            return Set.copyOf(ids.stream().filter(id -> id == 48L || id == 49L).toList());
        });
        validator = new ChatbotSourceValidator(repository);
    }

    private static ChatbotAiAnswerResponse response(String basisType, String label, List<Source> sources) {
        return new ChatbotAiAnswerResponse(basisType, label, "답변", sources, 0.7, false);
    }

    private static Source report(Long sourceId, Long reportId) {
        return new Source("REPORT", sourceId, reportId, "임장 리포트", "교통", null, "2026-07-25T16:00:00+09:00", null);
    }

    private static Source web(String url) {
        return new Source("WEB", null, null, "단지 소개", null, url, "2026-07-31", null);
    }

    @Test
    void 정상_리포트_웹_실거래_출처는_그대로_통과하고_조회_시점이_기록된다() {
        Source transaction = new Source("REAL_ESTATE_TRANSACTION", null, null, "실거래 12건", "최근 12개월",
                null, "2026-10-01", new TransactionFilter(84.97, "2025-11-05"));

        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("REPORT", "리포트 기반", List.of(report(48L, 48L), web("https://example.com/a"), transaction)),
                RECEIVED);

        assertThat(result.basisType()).isEqualTo("REPORT");
        assertThat(result.basisLabel()).isEqualTo("리포트 기반");
        assertThat(result.sources()).hasSize(3);
        assertThat(result.sources()).extracting(ChatbotSourceValidator.StoredSource::retrievedAt)
                .containsOnly(RECEIVED_SEOUL);
        assertThat(result.sources()).extracting(ChatbotSourceValidator.StoredSource::sourceAt)
                .containsExactly("2026-07-25T16:00:00+09:00", "2026-07-31", "2026-10-01");
        assertThat(result.sources().get(2).transactionFilter()).isEqualTo(new TransactionFilter(84.97, "2025-11-05"));
        assertThat(result.reportIds()).containsExactly(48L);
    }

    @Test
    void 다른_단지_미완료_없는_리포트는_버린다() {
        // 77은 저장소가 이 단지의 DONE 리포트로 돌려주지 않는다(다른 단지·미완료·없음 모두 같은 결과).
        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("REPORT", "리포트 기반", List.of(report(77L, 77L), report(49L, 49L))), RECEIVED);

        assertThat(result.sources()).extracting(ChatbotSourceValidator.StoredSource::reportId).containsExactly(49L);
        assertThat(result.reportIds()).containsExactly(49L);
        assertThat(result.basisType()).isEqualTo("REPORT");
    }

    @Test
    void 리포트_ID가_없거나_sourceId와_다르면_버린다() {
        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("REPORT", "리포트 기반", List.of(report(49L, 48L), report(48L, null), report(null, 48L))),
                RECEIVED);

        assertThat(result.sources()).hasSize(1);
        assertThat(result.sources().get(0).reportId()).isEqualTo(48L);
        assertThat(result.sources().get(0).sourceId()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "/relative/path",
            "example.com/no-scheme",
            "ftp://example.com/file",
            "https://user:pw@example.com/a",
            "https:///no-host",
            "https://example.com/a b",
            "data:text/html,hi",
            "https://example.com/‮gnp.exe",
            "https://exa​mple.com/a",
            "//example.com/protocol-relative",
            "https://evil.example.com\\@good.example.com/",
            "https://:443/a",
            "https://example.com:abc/a",
            "https://-bad.example.com/a",
            "https://exa%2Emple.com/a",
            ""
    })
    void 안전하지_않은_웹_주소는_버린다(String url) {
        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("WEB", "웹 기반", List.of(web(url), web("https://news.example.com/x?y=1"))), RECEIVED);

        assertThat(result.sources()).extracting(ChatbotSourceValidator.StoredSource::url)
                .containsExactly("https://news.example.com/x?y=1");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/s?q=a|b",
            "https://부동산.kr/x",
            "https://my_host.example.com/a",
            "HTTPS://EXAMPLE.COM/A",
            "http://example.com:8080/a?b=c#d",
            "https://example.com",
            "https://example.com?q=1"
    })
    void 실제_검색_결과에_나오는_웹_주소는_통과한다(String url) {
        assertThat(ChatbotSourceValidator.isSafeWebUrl(url)).isTrue();
    }

    @Test
    void 너무_긴_웹_주소와_null_주소는_버린다() {
        String longUrl = "https://example.com/" + "a".repeat(ChatbotSourceValidator.MAX_URL_LENGTH);
        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("WEB", "웹 기반", List.of(web(longUrl), web(null))), RECEIVED);

        assertThat(result.sources()).isEmpty();
        assertThat(result.basisType()).isEqualTo("NONE");
        assertThat(result.basisLabel()).isNull();
    }

    @Test
    void 출처는_최대_20건까지만_검증하고_나머지는_버린다() {
        List<Source> many = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            many.add(web("https://example.com/" + i));
        }

        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID, response("WEB", "웹 기반", many), RECEIVED);

        assertThat(result.sources()).hasSize(ChatbotSourceValidator.MAX_SOURCES);
        assertThat(result.sources().get(19).url()).isEqualTo("https://example.com/19");
    }

    @Test
    void 너무_긴_제목은_버리고_너무_긴_항목_라벨은_비운다() {
        Source longTitle = new Source("WEB", null, null, "가".repeat(ChatbotSourceValidator.MAX_TITLE_LENGTH + 1),
                null, "https://example.com/a", null, null);
        Source longLabel = new Source("WEB", null, null, "문서", "나".repeat(ChatbotSourceValidator.MAX_SECTION_LABEL_LENGTH + 1),
                "https://example.com/b", null, null);

        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("WEB", "웹 기반", List.of(longTitle, longLabel)), RECEIVED);

        assertThat(result.sources()).hasSize(1);
        assertThat(result.sources().get(0).url()).isEqualTo("https://example.com/b");
        assertThat(result.sources().get(0).sectionLabel()).isNull();
    }

    @Test
    void 제목과_라벨의_숨은_문자는_지우고_출처는_유지한다() {
        Source bidiTitle = new Source("WEB", null, null, "공식‮문서", null, "https://example.com/a", null, null);
        Source zeroWidthLabel = new Source("WEB", null, null, "문서\t후기", "교​통", "https://example.com/b", null, null);
        // 이모지 결합 문자(U+200D)가 있는 실제 검색 제목도 버리지 않는다.
        Source emojiTitle = new Source("WEB", null, null, "우리 가족👨‍👩 이사 후기", null,
                "https://example.com/c", null, null);
        Source onlyHidden = new Source("WEB", null, null, "​‮", null, "https://example.com/d", null, null);

        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("WEB", "웹 기반", List.of(bidiTitle, zeroWidthLabel, emojiTitle, onlyHidden)), RECEIVED);

        assertThat(result.basisType()).isEqualTo("WEB");
        assertThat(result.sources()).extracting(ChatbotSourceValidator.StoredSource::title)
                .containsExactly("공식문서", "문서 후기", "우리 가족👨👩 이사 후기");
        assertThat(result.sources().get(1).sectionLabel()).isEqualTo("교통");
    }

    @Test
    void 알_수_없는_유형_빈_제목_null_항목은_버린다() {
        List<Source> sources = new ArrayList<>();
        sources.add(null);
        sources.add(new Source("FIELD_PHOTO", 1L, null, "사진", null, null, null, null));
        sources.add(new Source(null, null, null, "유형 없음", null, "https://example.com", null, null));
        sources.add(new Source("WEB", null, null, " ", null, "https://example.com", null, null));
        sources.add(web("https://example.com/ok"));

        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("WEB", "웹 기반", sources), RECEIVED);

        assertThat(result.sources()).extracting(ChatbotSourceValidator.StoredSource::url)
                .containsExactly("https://example.com/ok");
        assertThat(result.basisType()).isEqualTo("WEB");
    }

    @Test
    void 유형에_맞지_않는_필드는_비운다() {
        Source reportWithUrl = new Source("REPORT", 48L, 48L, "리포트", null, "https://evil.example.com",
                null, new TransactionFilter(59.9, "2026-01-01"));
        Source webWithIds = new Source("WEB", 48L, 48L, "웹", null, "https://example.com",
                null, new TransactionFilter(59.9, "2026-01-01"));
        Source transactionWithIds = new Source("REAL_ESTATE_TRANSACTION", 7L, 48L, "실거래", null,
                "https://example.com", "2026-10-01", null);

        List<ChatbotSourceValidator.StoredSource> stored = validator.validate(APARTMENT_ID,
                response("REPORT", "리포트 기반", List.of(reportWithUrl, webWithIds, transactionWithIds)),
                RECEIVED).sources();

        assertThat(stored.get(0).url()).isNull();
        assertThat(stored.get(0).transactionFilter()).isNull();
        assertThat(stored.get(1).sourceId()).isNull();
        assertThat(stored.get(1).reportId()).isNull();
        assertThat(stored.get(1).transactionFilter()).isNull();
        assertThat(stored.get(2).sourceId()).isNull();
        assertThat(stored.get(2).reportId()).isNull();
        assertThat(stored.get(2).url()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"어제", "2026-13-01", "2026/10/01", "1730000000", "2026-10-01T25:00:00"})
    void 형식이_맞지_않는_기준_시점은_null로_둔다(String sourceAt) {
        Source source = new Source("WEB", null, null, "문서", null, "https://example.com", sourceAt, null);

        ChatbotSourceValidator.Result result = validator.validate(APARTMENT_ID,
                response("WEB", "웹 기반", List.of(source)), RECEIVED);

        assertThat(result.sources()).hasSize(1);
        assertThat(result.sources().get(0).sourceAt()).isNull();
        assertThat(result.sources().get(0).retrievedAt()).isEqualTo(RECEIVED_SEOUL);
    }

    @Test
    void 기준_시점이_없는_출처도_유지하고_null로_둔다() {
        Source source = new Source("WEB", null, null, "문서", null, "https://example.com", null, null);

        assertThat(validator.validate(APARTMENT_ID, response("WEB", "웹 기반", List.of(source)), RECEIVED)
                .sources().get(0).sourceAt()).isNull();
    }

    @Test
    void 오프셋_없는_일시와_날짜는_그대로_둔다() {
        assertThat(ChatbotSourceValidator.isoTimeOrNull("2026-07-25T16:00:00")).isEqualTo("2026-07-25T16:00:00");
        assertThat(ChatbotSourceValidator.isoTimeOrNull("2026-07-25")).isEqualTo("2026-07-25");
        assertThat(ChatbotSourceValidator.isoTimeOrNull("2026-07-25T07:00:00Z")).isEqualTo("2026-07-25T07:00:00Z");
    }

    @Test
    void 원래_출처가_없는_답변은_판정을_그대로_둔다() {
        ChatbotSourceValidator.Result none = validator.validate(APARTMENT_ID,
                response("NONE", null, List.of()), RECEIVED);
        ChatbotSourceValidator.Result webWithoutSources = validator.validate(APARTMENT_ID,
                response("WEB", "웹 기반", null), RECEIVED);

        assertThat(none.basisType()).isEqualTo("NONE");
        assertThat(none.sources()).isEmpty();
        assertThat(webWithoutSources.basisType()).isEqualTo("WEB");
        assertThat(webWithoutSources.basisLabel()).isEqualTo("웹 기반");
        verify(repository, never()).findDoneReportIds(eq(APARTMENT_ID), eq(List.of(48L)));
    }

    @Test
    void 리포트_출처가_없으면_리포트_ID를_빈_목록으로_조회한다() {
        validator.validate(APARTMENT_ID, response("WEB", "웹 기반", List.of(web("https://example.com"))), RECEIVED);

        verify(repository).findDoneReportIds(APARTMENT_ID, List.of());
    }

    @Test
    void 같은_리포트를_여러_번_인용해도_한_번만_조회한다() {
        validator.validate(APARTMENT_ID,
                response("REPORT", "리포트 기반", List.of(report(48L, 48L), report(48L, 48L))), RECEIVED);

        verify(repository).findDoneReportIds(APARTMENT_ID, List.of(48L));
    }
}
