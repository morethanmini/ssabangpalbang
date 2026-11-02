package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPhotoProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PhotoBody;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotPublicPhotoRepository;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotPublicPhotoRepository.ServablePhoto;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatbotPublicPhotoServiceTest {

    private static final Long APARTMENT_ID = 15L;
    private static final Instant EXPIRES = Instant.parse("2026-10-30T01:00:00Z");

    @Mock
    private ChatbotPublicPhotoRepository repository;
    @Mock
    private MediaAccessUrlProvider mediaAccessUrlProvider;

    private ChatbotPublicPhotoService service;

    @BeforeEach
    void setUp() {
        service = new ChatbotPublicPhotoService(
                repository,
                mediaAccessUrlProvider,
                new ChatbotPhotoProperties(2),
                new ObjectMapper()
        );
    }

    private static ServablePhoto photo(long derivativeId, String category) {
        return new ServablePhoto(
                derivativeId, derivativeId + 1000, 48L, category, LocalDate.of(2026, 10, 20)
        );
    }

    @Test
    void 사진_질문이_아니면_공개_사진을_조회하지_않는다() {
        assertThat(service.selectRefsJson(APARTMENT_ID, "교통 어때요?")).isNull();

        verify(repository, never()).findServableByApartment(any());
    }

    @Test
    void 주차장_사진_질문은_주차_범주만_최대_장수까지_고른다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "소음"), photo(2, "주차"), photo(3, "주차"), photo(4, "주차")
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "주차장 사진 보여줘");

        assertThat(json).contains("\"derivativeId\":2").contains("\"derivativeId\":3")
                .doesNotContain("\"derivativeId\":1").doesNotContain("\"derivativeId\":4");
    }

    @Test
    void 물은_범주_사진이_없으면_다른_범주로_대체하지_않는다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(photo(1, "소음")));

        assertThat(service.selectRefsJson(APARTMENT_ID, "놀이터 사진 있어?")).isNull();
    }

    @Test
    void 범주를_특정하지_않은_사진_질문은_최근_사진을_고른다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "소음"), photo(2, "주차"), photo(3, "조경")
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "사진 보여줘");

        assertThat(json).contains("\"derivativeId\":1").contains("\"derivativeId\":2")
                .doesNotContain("\"derivativeId\":3");
    }

    private static ServablePhoto photo(long derivativeId, String category, long reportId) {
        return new ServablePhoto(
                derivativeId, derivativeId + 1000, reportId, category, LocalDate.of(2026, 10, 20)
        );
    }

    @Test
    void 놀이터_사진은_범주에_놀이가_없으면_체크리스트_분류_단지환경_사진을_고른다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "주차"), photo(2, "단지환경"), photo(3, "소음")
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "놀이터 사진 보여줘");

        assertThat(json).contains("\"derivativeId\":2")
                .doesNotContain("\"derivativeId\":1").doesNotContain("\"derivativeId\":3");
    }

    @Test
    void 범주에_시설_이름이_직접_있으면_넓은_분류보다_먼저_고른다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "단지환경"), photo(2, "놀이터")
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "놀이터 사진");

        assertThat(json).contains("\"derivativeId\":2").doesNotContain("\"derivativeId\":1");
    }

    @Test
    void 예전_분류_이름도_같은_주제로_찾는다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "주차환경"), photo(2, "소음환경"), photo(3, "교육환경")
        ));

        assertThat(service.selectRefsJson(APARTMENT_ID, "지하주차장 사진")).contains("\"derivativeId\":1")
                .doesNotContain("\"derivativeId\":2");
        assertThat(service.selectRefsJson(APARTMENT_ID, "층간소음 어떤지 사진으로 보여줘"))
                .contains("\"derivativeId\":2").doesNotContain("\"derivativeId\":1");
        assertThat(service.selectRefsJson(APARTMENT_ID, "학교 가는 길 사진")).contains("\"derivativeId\":3")
                .doesNotContain("\"derivativeId\":1");
    }

    @Test
    void 지하철_버스_질문은_교통_사진을_고른다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "주차"), photo(2, "교통")
        ));

        assertThat(service.selectRefsJson(APARTMENT_ID, "지하철역 가는 길 사진"))
                .contains("\"derivativeId\":2").doesNotContain("\"derivativeId\":1");
    }

    @Test
    void 넓은_분류에도_맞는_사진이_없으면_다른_범주로_대체하지_않는다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "주차"), photo(2, "교통")
        ));

        assertThat(service.selectRefsJson(APARTMENT_ID, "놀이터 사진 있어?")).isNull();
    }

    @Test
    void 리뷰라는_말은_조망_질문으로_보지_않는다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "주차"), photo(2, "교통")
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "리뷰 사진 보여줘");

        assertThat(json).contains("\"derivativeId\":1").contains("\"derivativeId\":2");
    }

    @Test
    void 답변이_인용한_리포트의_사진을_먼저_고르고_그_안에서는_최근_순을_지킨다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "주차", 10L), photo(2, "주차", 20L), photo(3, "주차", 20L), photo(4, "주차", 30L)
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "주차장 사진", List.of(20L));

        assertThat(json).isEqualTo(
                "[{\"derivativeId\":2,\"category\":\"주차\"},{\"derivativeId\":3,\"category\":\"주차\"}]");
    }

    @Test
    void 인용_리포트에_맞는_범주_사진이_없으면_다른_리포트의_맞는_사진을_고른다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "주차", 10L), photo(2, "소음", 20L)
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "주차장 사진", List.of(20L));

        assertThat(json).contains("\"derivativeId\":1").doesNotContain("\"derivativeId\":2");
    }

    @Test
    void 범주를_특정하지_않은_질문도_인용_리포트_사진을_먼저_고른다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                photo(1, "소음", 10L), photo(2, "주차", 10L), photo(3, "조경", 20L)
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "사진 보여줘", List.of(20L));

        assertThat(json).isEqualTo(
                "[{\"derivativeId\":3,\"category\":\"조경\"},{\"derivativeId\":1,\"category\":\"소음\"}]");
    }

    @Test
    void 리포트_ID가_없는_사진이_섞여_있어도_선택이_실패하지_않는다() {
        ServablePhoto noReport = new ServablePhoto(1L, 1001L, null, "주차", LocalDate.of(2026, 10, 20));
        when(repository.findServableByApartment(APARTMENT_ID)).thenReturn(List.of(
                noReport, photo(2, "주차", 20L)
        ));

        String json = service.selectRefsJson(APARTMENT_ID, "주차장 사진", List.of(20L));

        assertThat(json).isEqualTo(
                "[{\"derivativeId\":2,\"category\":\"주차\"},{\"derivativeId\":1,\"category\":\"주차\"}]");
    }

    @Test
    void 사진_조회가_실패해도_텍스트_답변을_막지_않는다() {
        when(repository.findServableByApartment(APARTMENT_ID)).thenThrow(new IllegalStateException("db"));

        assertThat(service.selectRefsJson(APARTMENT_ID, "주차장 사진")).isNull();
    }

    @Test
    void 철회되어_더_이상_내보낼_수_없는_사진은_조회_때_빠진다() {
        String refs = "[{\"derivativeId\":2,\"category\":\"주차\"},{\"derivativeId\":3,\"category\":\"주차\"}]";
        when(repository.findServableByDerivativeIds(eq(APARTMENT_ID), anyCollection()))
                .thenReturn(List.of(photo(2, "주차")));
        when(mediaAccessUrlProvider.issueAll(anyCollection()))
                .thenReturn(Map.of(1002L, new MediaAccessUrl("https://cdn.example/p2", EXPIRES)));

        Map<Long, List<PhotoBody>> result = service.resolveAll(APARTMENT_ID, Map.of(9L, refs));

        assertThat(result.get(9L)).hasSize(1);
        PhotoBody body = result.get(9L).get(0);
        assertThat(body.photoId()).isEqualTo(2L);
        assertThat(body.url()).isEqualTo("https://cdn.example/p2");
        assertThat(body.apartmentId()).isEqualTo(APARTMENT_ID);
        assertThat(body.caption()).isEqualTo("주차 임장 사진 · 2026-10-20");
    }

    @Test
    void 전부_철회되면_빈_목록이고_URL을_발급하지_않는다() {
        String refs = "[{\"derivativeId\":2,\"category\":\"주차\"}]";
        when(repository.findServableByDerivativeIds(eq(APARTMENT_ID), anyCollection())).thenReturn(List.of());
        when(mediaAccessUrlProvider.issueAll(anyCollection())).thenReturn(Map.of());

        Map<Long, List<PhotoBody>> result = service.resolveAll(APARTMENT_ID, Map.of(9L, refs));

        assertThat(result.get(9L)).isEmpty();
    }

    @Test
    void 확인에_실패하면_사진을_내보내지_않는다() {
        when(repository.findServableByDerivativeIds(eq(APARTMENT_ID), anyCollection()))
                .thenThrow(new IllegalStateException("db"));

        Map<Long, List<PhotoBody>> result = service.resolveAll(
                APARTMENT_ID, Map.of(9L, "[{\"derivativeId\":2,\"category\":\"주차\"}]"));

        assertThat(result).isEmpty();
    }

    @Test
    void 참조가_없거나_깨져_있으면_저장소를_부르지_않는다() {
        Map<Long, List<PhotoBody>> result = service.resolveAll(APARTMENT_ID, Map.of(9L, "not-json"));

        assertThat(result).isEmpty();
        verify(repository, never()).findServableByDerivativeIds(any(), anyCollection());
    }
}
