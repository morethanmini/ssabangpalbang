package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPlaceProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.ReferencePointKind;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult;
import com.ssafy.ssabangpalbang.chatbot.dto.WalkingEstimate;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PlaceSearchBody;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.service.LocationLedgerUnavailableException;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageRecorder;
import com.ssafy.ssabangpalbang.moderation.text.AiOutputModerationPolicy;
import com.ssafy.ssabangpalbang.moderation.text.CommunityTextModerator;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatbotPlaceAnswerServiceTest {

    private static final Long APARTMENT_ID = 15L;
    private static final Long MEMBER_ID = 7L;
    private static final Instant NOW = Instant.parse("2026-11-09T07:00:00Z");

    @Mock
    private ChatbotPlaceSearchService placeSearchService;
    @Mock
    private ApartmentRepository apartmentRepository;
    @Mock
    private LocationUsageRecorder locationUsageRecorder;
    @Mock
    private PlaceWalkingEstimateService walkingEstimateService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ChatbotPlaceAnswerService service;

    @BeforeEach
    void setUp() {
        service = new ChatbotPlaceAnswerService(
                placeSearchService,
                new ChatbotPlaceProperties(2000, 2000, 10),
                apartmentRepository,
                objectMapper,
                locationUsageRecorder,
                walkingEstimateService,
                new AiOutputModerationPolicy(new CommunityTextModerator(new PublicTextPrivacyInspector()))
        );
    }

    private static PlaceSearchResult.Place place(String id, String name, double lat, double lng, int distance) {
        return new PlaceSearchResult.Place(id, name, "가정,생활 > 편의점", "서울 성동구 " + name,
                lat, lng, distance, "http://place.map.kakao.com/" + id);
    }

    private static PlaceSearchResult found(ReferencePointKind kind, PlaceSearchResult.Place... places) {
        return new PlaceSearchResult(PlaceSearchResult.Status.FOUND, kind, List.of(places));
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
    void 기준점이_바뀌면_그_기준으로_검색하고_기준점_종류를_표시한다() {
        givenApartmentCenter();
        double[] cell = ChatbotPlaceAnswerService.gridCenter(37.5, 127.1);
        when(placeSearchService.search(eq(FacilityType.CONVENIENCE_STORE), eq(37.0), eq(127.0),
                eq(ReferencePointKind.COMPLEX_CENTER), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER, place("1", "단지앞 편의점", 37.001, 127.0, 110)));
        when(placeSearchService.search(eq(FacilityType.CONVENIENCE_STORE), eq(cell[0]), eq(cell[1]),
                eq(ReferencePointKind.CURRENT_LOCATION), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.CURRENT_LOCATION, place("2", "내 근처 편의점", 37.501, 127.1, 90)));

        var center = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();
        var current = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE,
                new PlaceSearchOrigin(MEMBER_ID, 37.5, 127.1), NOW).toBody();

        assertThat(center.locationBasis()).isEqualTo("APARTMENT_CENTER");
        assertThat(center.places()).extracting(p -> p.placeId()).containsExactly("1");
        assertThat(current.locationBasis()).isEqualTo("CURRENT_LOCATION");
        assertThat(current.places()).extracting(p -> p.placeId()).containsExactly("2");
    }

    @Test
    void AI014_이름에_금칙어가_있는_장소_카드만_빼고_모두_걸리면_결과_없음이다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER,
                        place("1", "토토사이트 홍보 편의점", 37.001, 127.0, 100),
                        place("2", "GS25 옥수점", 37.002, 127.0, 200)))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER,
                        place("3", "사설토토 안내소", 37.003, 127.0, 300)));

        PlaceSearchBody partial = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();
        PlaceSearchBody allFiltered = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();

        assertThat(partial.status()).isEqualTo("FOUND");
        assertThat(partial.places()).extracting(p -> p.placeId()).containsExactly("2");
        assertThat(allFiltered.status()).isEqualTo("NO_RESULT");
        assertThat(allFiltered.places()).isEmpty();
    }

    @Test
    void 단지_중심_기준은_장소_원본과_1m_거리를_그대로_두고_검색_시각과_출처를_남긴다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER, place("26338954", "GS25 옥수점", 37.54321, 127.01234, 123)));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();

        assertThat(body.status()).isEqualTo("FOUND");
        assertThat(body.retryable()).isFalse();
        assertThat(body.provider()).isEqualTo("KAKAO_LOCAL");
        assertThat(body.retrievedAt()).isEqualTo("2026-11-09T16:00:00+09:00");
        assertThat(body.radiusMeters()).isEqualTo(2000);
        assertThat(body.distanceRoundingMeters()).isNull();
        assertThat(body.facilityLabel()).isEqualTo("편의점");
        var place = body.places().get(0);
        assertThat(place.placeId()).isEqualTo("26338954");
        assertThat(place.name()).isEqualTo("GS25 옥수점");
        assertThat(place.latitude()).isEqualTo(37.54321);
        assertThat(place.longitude()).isEqualTo(127.01234);
        assertThat(place.distanceMeters()).isEqualTo(123);
        assertThat(place.placeUrl()).isEqualTo("https://place.map.kakao.com/26338954");
        // 단지 중심은 사용자 위치가 아니라 원장에 남기지 않는다.
        verifyNoInteractions(locationUsageRecorder);
    }

    @Test
    void 내_위치_기준이면_카카오에는_격자_중심만_보내고_거리는_100m_단위로_저장한다() throws Exception {
        double[] cell = ChatbotPlaceAnswerService.gridCenter(37.5987654, 127.1987654);
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.CURRENT_LOCATION,
                        place("1", "편의점 A", 37.6, 127.2, 123),
                        place("2", "편의점 B", 37.601, 127.201, 349),
                        place("3", "편의점 C", 37.602, 127.202, 1951)));

        String json = service.searchJson(APARTMENT_ID, "근처 편의점 있어?",
                new PlaceSearchOrigin(MEMBER_ID, 37.5987654, 127.1987654), NOW);

        ArgumentCaptor<Double> lat = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Double> lng = ArgumentCaptor.forClass(Double.class);
        verify(placeSearchService).search(eq(FacilityType.CONVENIENCE_STORE), lat.capture(), lng.capture(),
                eq(ReferencePointKind.CURRENT_LOCATION), isNull(), isNull());
        assertThat(lat.getValue()).isEqualTo(cell[0]);
        assertThat(lng.getValue()).isEqualTo(cell[1]);
        assertThat(lat.getValue()).isNotEqualTo(37.5987654);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("distanceRoundingMeters").asInt()).isEqualTo(100);
        List<Integer> distances = new java.util.ArrayList<>();
        node.get("places").forEach(p -> distances.add(p.get("distanceMeters").asInt()));
        assertThat(distances).containsExactly(100, 300, 2000);
        assertThat(json).doesNotContain("37.5987654", "127.1987654", "37.598", "127.198");
        assertThat(service.parse(1L, json).distanceRoundingMeters()).isEqualTo(100);
    }

    @Test
    void 같은_격자_안의_다른_두_사용자는_같은_저장_결과를_받아_원점을_되찾을_수_없다() {
        double[] cell = ChatbotPlaceAnswerService.gridCenter(37.5, 127.1);
        // 격자 반 칸(약 250m)보다 훨씬 작게 떨어진 두 사용자.
        PlaceSearchOrigin first = new PlaceSearchOrigin(MEMBER_ID, cell[0] + 0.0005, cell[1] - 0.0005);
        PlaceSearchOrigin second = new PlaceSearchOrigin(8L, cell[0] - 0.0004, cell[1] + 0.0006);
        when(placeSearchService.search(eq(FacilityType.HOSPITAL), eq(cell[0]), eq(cell[1]),
                eq(ReferencePointKind.CURRENT_LOCATION), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.CURRENT_LOCATION,
                        place("10", "병원 A", 37.501, 127.101, 412),
                        place("11", "병원 B", 37.502, 127.099, 777)));

        String a = service.searchJson(APARTMENT_ID, "근처 병원 있어?", first, NOW);
        String b = service.searchJson(APARTMENT_ID, "근처 병원 있어?", second, NOW);

        assertThat(a).isNotNull().isEqualTo(b);
        verify(placeSearchService, times(2)).search(FacilityType.HOSPITAL, cell[0], cell[1],
                ReferencePointKind.CURRENT_LOCATION, null, null);
    }

    @Test
    void 격자는_약_500m_간격이고_같은_칸은_같은_중심이_된다() {
        double[] a = ChatbotPlaceAnswerService.gridCenter(37.50001, 127.00001);
        double[] b = ChatbotPlaceAnswerService.gridCenter(37.50002, 127.00002);
        double[] far = ChatbotPlaceAnswerService.gridCenter(37.51, 127.01);
        assertThat(a).containsExactly(b);
        assertThat(far).isNotEqualTo(a);
        double latStepMeters = 500.0;
        // 원점과 중심의 거리는 반 칸 대각선(약 354m)을 넘지 않는다.
        double dLat = (a[0] - 37.50001) * 111_320.0;
        double dLng = (a[1] - 127.00001) * 111_320.0 * Math.cos(Math.toRadians(a[0]));
        assertThat(Math.hypot(dLat, dLng)).isLessThanOrEqualTo(Math.hypot(latStepMeters / 2, latStepMeters / 2) + 1);
        assertThat(ChatbotPlaceAnswerService.roundDistance(149)).isEqualTo(100);
        assertThat(ChatbotPlaceAnswerService.roundDistance(150)).isEqualTo(200);
        assertThat(ChatbotPlaceAnswerService.roundDistance(40)).isZero();
    }

    @Test
    void 내_위치를_실제로_검색에_쓸_때만_원장에_USED를_남기고_버린_위치는_RECEIVED_UNUSED다() {
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.NO_RESULT, ReferencePointKind.CURRENT_LOCATION, List.of()));
        PlaceSearchOrigin origin = new PlaceSearchOrigin(MEMBER_ID, 37.5, 127.1);

        service.searchJson(APARTMENT_ID, "근처 편의점 있어?", origin, NOW);
        service.recordDiscardedLocation(origin);
        service.recordDiscardedLocation(null);

        verify(locationUsageRecorder).record(MEMBER_ID, LocationUsagePurpose.CHATBOT_LOCATION,
                LocationUsageOutcome.USED, null, null);
        verify(locationUsageRecorder).record(MEMBER_ID, LocationUsagePurpose.CHATBOT_LOCATION,
                LocationUsageOutcome.RECEIVED_UNUSED, null, null);
        org.mockito.Mockito.verifyNoMoreInteractions(locationUsageRecorder);
    }

    @Test
    void 원장_기록이_실패하면_내_위치를_버리고_단지_중심으로_찾는다() {
        givenApartmentCenter();
        doThrow(new LocationLedgerUnavailableException(LocationUsagePurpose.CHATBOT_LOCATION, new IllegalStateException()))
                .when(locationUsageRecorder).record(any(), any(), any(), any(), any());
        when(placeSearchService.search(eq(FacilityType.CONVENIENCE_STORE), eq(37.0), eq(127.0),
                eq(ReferencePointKind.COMPLEX_CENTER), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER, place("1", "단지앞 편의점", 37.001, 127.0, 80)));

        String json = service.searchJson(APARTMENT_ID, "근처 편의점 있어?",
                new PlaceSearchOrigin(MEMBER_ID, 37.5, 127.1), NOW);

        PlaceSearchBody body = service.parse(1L, json);
        assertThat(body.status()).isEqualTo("FOUND");
        assertThat(body.locationBasis()).isEqualTo("APARTMENT_CENTER");
        assertThat(body.distanceRoundingMeters()).isNull();
        // 사용자 위치(격자 중심)는 카카오로 보내지 않는다.
        verify(placeSearchService, times(1)).search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull());
        verify(placeSearchService, org.mockito.Mockito.never()).search(any(), anyDouble(), anyDouble(),
                eq(ReferencePointKind.CURRENT_LOCATION), isNull(), isNull());
    }

    @Test
    void 결과_없음과_외부_실패_쿼터_초과는_다른_상태다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.NO_RESULT, ReferencePointKind.COMPLEX_CENTER, List.of()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.QUOTA_EXCEEDED, ReferencePointKind.COMPLEX_CENTER, List.of()))
                .thenReturn(new PlaceSearchResult(PlaceSearchResult.Status.PROVIDER_UNAVAILABLE, ReferencePointKind.COMPLEX_CENTER, List.of()))
                .thenThrow(new IllegalStateException("boom"));

        PlaceSearchBody none = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW).toBody();
        PlaceSearchBody quota = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW).toBody();
        PlaceSearchBody down = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW).toBody();
        PlaceSearchBody thrown = service.search(APARTMENT_ID, FacilityType.HOSPITAL, null, NOW).toBody();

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
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER, place("9", "옥수초등학교", 37.0, 127.0, 300)));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.ELEMENTARY_SCHOOL, null, NOW).toBody();

        assertThat(body.notice()).isEqualTo(PlaceSearchResult.SCHOOL_ASSIGNMENT_NOTICE);
    }

    @Test
    void 장소_질문이_아니면_검색하지_않고_단지_좌표도_내_위치도_없으면_결과를_붙이지_않는다() {
        assertThat(service.searchJson(APARTMENT_ID, "관리비 어때?", null, NOW)).isNull();
        verifyNoInteractions(placeSearchService);

        when(apartmentRepository.findById(APARTMENT_ID)).thenReturn(Optional.empty());
        assertThat(service.searchJson(APARTMENT_ID, "근처 편의점 있어?", null, NOW)).isNull();
        verifyNoInteractions(placeSearchService);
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

    @Test
    void 단지_중심_기준은_가까운_3곳만_도보_경로를_조회하고_직선거리와_따로_남긴다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER,
                        place("1", "편의점 A", 37.001, 127.0, 110),
                        place("2", "편의점 B", 37.002, 127.0, 220),
                        place("3", "편의점 C", 37.003, 127.0, 330),
                        place("4", "편의점 D", 37.004, 127.0, 440)));
        when(walkingEstimateService.estimate(37.0, 127.0, 37.001, 127.0))
                .thenReturn(WalkingEstimate.ok(180, 61));
        when(walkingEstimateService.estimate(37.0, 127.0, 37.002, 127.0))
                .thenReturn(WalkingEstimate.failed(WalkingEstimate.Status.NO_ROUTE));
        when(walkingEstimateService.estimate(37.0, 127.0, 37.003, 127.0))
                .thenReturn(WalkingEstimate.failed(WalkingEstimate.Status.QUOTA_EXCEEDED));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();

        var first = body.places().get(0);
        assertThat(first.distanceMeters()).isEqualTo(110);
        assertThat(first.walkingStatus()).isEqualTo("OK");
        assertThat(first.walkingDistanceMeters()).isEqualTo(180);
        assertThat(first.walkingDurationSeconds()).isEqualTo(61);
        assertThat(first.walkingMinutes()).isEqualTo(2);
        assertThat(body.places()).extracting(p -> p.walkingStatus())
                .containsExactly("OK", "NO_ROUTE", "QUOTA_EXCEEDED", "NOT_REQUESTED");
        // 실패·미조회 장소는 도보 값이 없고, 직선거리로 채우지 않는다.
        assertThat(body.places().subList(1, 4)).allSatisfy(p -> {
            assertThat(p.walkingDistanceMeters()).isNull();
            assertThat(p.walkingDurationSeconds()).isNull();
            assertThat(p.walkingMinutes()).isNull();
        });
        assertThat(body.places().get(1).distanceMeters()).isEqualTo(220);
        verify(walkingEstimateService, times(3)).estimate(anyDouble(), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    void 내_위치_기준은_도보_경로를_조회하지_않고_NOT_PROVIDED로_남긴다() {
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.CURRENT_LOCATION, place("1", "편의점 A", 37.6, 127.2, 123)));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE,
                new PlaceSearchOrigin(MEMBER_ID, 37.5987654, 127.1987654), NOW).toBody();

        assertThat(body.places()).singleElement().satisfies(p -> {
            assertThat(p.walkingStatus()).isEqualTo("NOT_PROVIDED");
            assertThat(p.walkingDurationSeconds()).isNull();
        });
        verify(walkingEstimateService, never()).estimate(anyDouble(), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    void 원장_기록에_실패해_단지_중심으로_찾으면_단지_좌표로만_도보_경로를_조회한다() {
        givenApartmentCenter();
        doThrow(new LocationLedgerUnavailableException(LocationUsagePurpose.CHATBOT_LOCATION, new IllegalStateException()))
                .when(locationUsageRecorder).record(any(), any(), any(), any(), any());
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER, place("1", "편의점 A", 37.001, 127.0, 110)));
        when(walkingEstimateService.estimate(37.0, 127.0, 37.001, 127.0))
                .thenReturn(WalkingEstimate.ok(150, 120));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE,
                new PlaceSearchOrigin(MEMBER_ID, 37.5, 127.1), NOW).toBody();

        assertThat(body.locationBasis()).isEqualTo("APARTMENT_CENTER");
        assertThat(body.places().get(0).walkingStatus()).isEqualTo("OK");
        // 사용자 좌표(37.5, 127.1)로는 도보 경로를 조회하지 않는다.
        verify(walkingEstimateService).estimate(37.0, 127.0, 37.001, 127.0);
        verify(walkingEstimateService, never()).estimate(eq(37.5), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    void 쿼터_초과나_장애가_나면_남은_장소는_호출하지_않고_같은_상태로_둔다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER,
                        place("1", "편의점 A", 37.001, 127.0, 110),
                        place("2", "편의점 B", 37.002, 127.0, 220),
                        place("3", "편의점 C", 37.003, 127.0, 330)));
        when(walkingEstimateService.estimate(37.0, 127.0, 37.001, 127.0))
                .thenReturn(WalkingEstimate.failed(WalkingEstimate.Status.QUOTA_EXCEEDED));

        PlaceSearchBody quota = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();

        assertThat(quota.places()).extracting(p -> p.walkingStatus())
                .containsExactly("QUOTA_EXCEEDED", "QUOTA_EXCEEDED", "QUOTA_EXCEEDED");
        verify(walkingEstimateService, times(1)).estimate(anyDouble(), anyDouble(), anyDouble(), anyDouble());

        when(walkingEstimateService.estimate(37.0, 127.0, 37.001, 127.0))
                .thenReturn(WalkingEstimate.unavailable());

        PlaceSearchBody unavailable = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();

        assertThat(unavailable.places()).extracting(p -> p.walkingStatus())
                .containsExactly("ROUTE_UNAVAILABLE", "ROUTE_UNAVAILABLE", "ROUTE_UNAVAILABLE");
        verify(walkingEstimateService, times(2)).estimate(anyDouble(), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    void 서비스가_돌려준_경로_없음과_쿼터_초과는_장소_상태로_그대로_남는다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER,
                        place("1", "편의점 A", 37.001, 127.0, 110),
                        place("2", "편의점 B", 37.002, 127.0, 220)));
        when(walkingEstimateService.estimate(37.0, 127.0, 37.001, 127.0))
                .thenReturn(WalkingEstimate.failed(WalkingEstimate.Status.NO_ROUTE));
        when(walkingEstimateService.estimate(37.0, 127.0, 37.002, 127.0))
                .thenReturn(WalkingEstimate.failed(WalkingEstimate.Status.QUOTA_EXCEEDED));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();

        // 경로 없음은 다음 장소 조회를 막지 않는다.
        assertThat(body.places()).extracting(p -> p.walkingStatus()).containsExactly("NO_ROUTE", "QUOTA_EXCEEDED");
        assertThat(body.places()).allSatisfy(p -> assertThat(p.walkingMinutes()).isNull());
        verify(walkingEstimateService, times(2)).estimate(anyDouble(), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    void 도보_계산이_예외를_던져도_장소_카드는_남고_ROUTE_UNAVAILABLE이다() {
        givenApartmentCenter();
        when(placeSearchService.search(any(), anyDouble(), anyDouble(), any(), isNull(), isNull()))
                .thenReturn(found(ReferencePointKind.COMPLEX_CENTER, place("1", "편의점 A", 37.001, 127.0, 110)));
        when(walkingEstimateService.estimate(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenThrow(new IllegalStateException("boom"));

        PlaceSearchBody body = service.search(APARTMENT_ID, FacilityType.CONVENIENCE_STORE, null, NOW).toBody();

        assertThat(body.status()).isEqualTo("FOUND");
        assertThat(body.places().get(0).walkingStatus()).isEqualTo("ROUTE_UNAVAILABLE");
    }

    @Test
    void 도보_필드가_없는_예전_저장_결과도_읽는다() {
        String legacy = """
                {"status":"FOUND","reason":null,"retryable":false,"facilityType":"CONVENIENCE_STORE",
                 "facilityLabel":"편의점","locationBasis":"APARTMENT_CENTER","radiusMeters":2000,
                 "distanceRoundingMeters":null,"provider":"KAKAO_LOCAL","retrievedAt":"2026-11-09T16:00:00+09:00",
                 "notice":null,"places":[{"placeId":"1","name":"A","category":"c","address":"a",
                 "latitude":37.0,"longitude":127.0,"distanceMeters":100,"placeUrl":"https://place.map.kakao.com/1"}]}
                """;

        PlaceSearchBody body = service.parse(1L, legacy);

        assertThat(body.places()).singleElement().satisfies(p -> {
            assertThat(p.walkingStatus()).isNull();
            assertThat(p.walkingMinutes()).isNull();
            assertThat(p.distanceMeters()).isEqualTo(100);
        });
    }
}
