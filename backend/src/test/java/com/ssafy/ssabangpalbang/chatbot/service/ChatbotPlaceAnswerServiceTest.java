package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPlaceProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.ReferencePointKind;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PlaceSearchBody;
import com.ssafy.ssabangpalbang.chatbot.integration.ChatbotAnswerRequestedEvent.SearchPoint;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatbotPlaceAnswerServiceTest {

    private static final Long APARTMENT_ID = 15L;
    private static final Instant NOW = Instant.parse("2026-11-09T07:00:00Z");

    @Mock
    private ChatbotPlaceSearchService placeSearchService;
    @Mock
    private ApartmentRepository apartmentRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ChatbotPlaceAnswerService service;

    @BeforeEach
    void setUp() {
        service = new ChatbotPlaceAnswerService(
                placeSearchService,
                new ChatbotPlaceProperties(2000, 2000, 10),
                apartmentRepository,
                objectMapper
        );
    }

    private static PlaceSearchResult.Place place(String id, String name, double lat, double lng, int distance) {
        return new PlaceSearchResult.Place(id, name, "가정,생활 > 편의점", "서울 성동구 " + name,
                lat, lng, distance, "http://place.map.kakao.com/" + id);
    }

    private void givenApartmentCenter() {
        Apartment apartment = Apartment.create(
                "A15", "래미안", "주소", "11200", "성동구", "옥수동",
                "1120011300", 127.0, 37.0, 1000, "2016-11", 1200
        );
        ReflectionTestUtils.setField(apartment, "id", APARTMENT_ID);
        when(apartmentRepository.findById(APARTMENT_ID)).thenReturn(Optional.of(apartment));
    }

    @Test
    void 기준_좌표가_바뀌면_그_좌표로_검색하고_기준점_종류를_표시한다() {
        givenApartmentCenter();
        when(placeSearchService.search(eq(FacilityType.CONVENIENCE_STORE), eq(37.0), eq(127.0),
                eq(ReferencePointKind.COMPLEX_CENTER), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.FOUND,
                        ReferencePointKind.COMPLEX_CENTER, List.of(place("1", "단지앞 편의점", 37.001, 127.0, 110))));
        when(placeSearchService.search(eq(FacilityType.CONVENIENCE_STORE), eq(37.5), eq(127.1),
                eq(ReferencePointKind.CURRENT_LOCATION), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.FOUND,
                        ReferencePointKind.CURRENT_LOCATION, List.of(place("2", "내 근처 편의점", 37.501, 127.1, 90))));

        PlaceSearchBody center = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW);
        PlaceSearchBody current = service.search(
                APARTMENT_ID, FacilityType.CONVENIENCE_STORE, new SearchPoint(37.5, 127.1), NOW);

        assertThat(center.locationBasis()).isEqualTo("APARTMENT_CENTER");
        assertThat(center.places()).extracting(p -> p.placeId()).containsExactly("1");
        assertThat(current.locationBasis()).isEqualTo("CURRENT_LOCATION");
        assertThat(current.places()).extracting(p -> p.placeId()).containsExactly("2");
    }

    @Test
    void 장소_ID_좌표_명칭은_검색_원본_그대로이고_검색_시각과_출처를_남긴다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.FOUND,
                        ReferencePointKind.COMPLEX_CENTER, List.of(place("26338954", "GS25 옥수점", 37.54321, 127.01234, 120))));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW);

        assertThat(body.status()).isEqualTo("FOUND");
        assertThat(body.retryable()).isFalse();
        assertThat(body.provider()).isEqualTo("KAKAO_LOCAL");
        assertThat(body.retrievedAt()).isEqualTo("2026-11-09T16:00:00+09:00");
        assertThat(body.radiusMeters()).isEqualTo(2000);
        assertThat(body.facilityLabel()).isEqualTo("편의점");
        assertThat(body.notice()).isNull();
        var place = body.places().get(0);
        assertThat(place.placeId()).isEqualTo("26338954");
        assertThat(place.name()).isEqualTo("GS25 옥수점");
        assertThat(place.latitude()).isEqualTo(37.54321);
        assertThat(place.longitude()).isEqualTo(127.01234);
        assertThat(place.distanceMeters()).isEqualTo(120);
        assertThat(place.placeUrl()).isEqualTo("https://place.map.kakao.com/26338954");
    }

    @Test
    void 결과_없음과_외부_실패_쿼터_초과는_다른_상태다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.NO_RESULT, ReferencePointKind.COMPLEX_CENTER, List.of()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.QUOTA_EXCEEDED, ReferencePointKind.COMPLEX_CENTER, List.of()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.PROVIDER_UNAVAILABLE, ReferencePointKind.COMPLEX_CENTER, List.of()))
                .thenThrow(new IllegalStateException("boom"));

        PlaceSearchBody none = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW);
        PlaceSearchBody quota = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW);
        PlaceSearchBody down = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW);
        PlaceSearchBody thrown = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW);

        assertThat(none.status()).isEqualTo("NO_RESULT");
        assertThat(none.retryable()).isFalse();
        assertThat(none.reason()).isNull();
        assertThat(quota.status()).isEqualTo("UNAVAILABLE");
        assertThat(quota.reason()).isEqualTo("QUOTA_EXCEEDED");
        assertThat(quota.retryable()).isTrue();
        assertThat(down.reason()).isEqualTo("PROVIDER_UNAVAILABLE");
        assertThat(thrown.status()).isEqualTo("UNAVAILABLE");
        assertThat(thrown.reason()).isEqualTo("PROVIDER_UNAVAILABLE");
    }

    @Test
    void 학교_결과에는_배정학교가_아니라는_안내를_붙인다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.FOUND,
                        ReferencePointKind.COMPLEX_CENTER, List.of(place("9", "옥수초등학교", 37.0, 127.0, 300))));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.ELEMENTARY_SCHOOL, null, NOW);

        assertThat(body.notice()).isEqualTo(PlaceSearchResult.SCHOOL_ASSIGNMENT_NOTICE);
    }

    @Test
    void 장소_질문이_아니면_검색하지_않고_단지_좌표가_없으면_결과를_붙이지_않는다() {
        assertThat(service.searchJson(APARTMENT_ID, "관리비 어때?", null, NOW)).isNull();
        verifyNoInteractions(placeSearchService);

        when(apartmentRepository.findById(APARTMENT_ID)).thenReturn(Optional.empty());
        assertThat(service.searchJson(APARTMENT_ID, "근처 편의점 있어?", null, NOW)).isNull();
        verifyNoInteractions(placeSearchService);
    }

    @Test
    void 저장_JSON에는_사용자_좌표가_없다() throws Exception {
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.FOUND,
                        ReferencePointKind.CURRENT_LOCATION, List.of(place("2", "편의점", 37.6001, 127.2001, 90))));

        String json = service.searchJson(APARTMENT_ID, "근처 편의점 있어?", new SearchPoint(37.5987654, 127.1987654), NOW);

        verify(placeSearchService).search(FacilityType.CONVENIENCE_STORE, 37.5987654, 127.1987654,
                ReferencePointKind.CURRENT_LOCATION, null, null);
        assertThat(json).doesNotContain("37.5987654", "127.1987654");
        assertThat(service.parse(1L, json).locationBasis()).isEqualTo("CURRENT_LOCATION");
        assertThat(objectMapper.readTree(json).has("places")).isTrue();
    }

    @Test
    void 카카오맵_장소_페이지만_https로_남긴다() {
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull("http://place.map.kakao.com/123"))
                .isEqualTo("https://place.map.kakao.com/123");
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull("https://place.map.kakao.com/123?x=1"))
                .isEqualTo("https://place.map.kakao.com/123");
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull("https://evil.example.com/123")).isNull();
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull("javascript:alert(1)")).isNull();
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull("https://user@place.map.kakao.com/1")).isNull();
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull("https://place.map.kakao.com:8443/1")).isNull();
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull("not a url")).isNull();
        assertThat(ChatbotPlaceAnswerService.kakaoPlaceUrlOrNull(null)).isNull();
    }
}
