package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPlaceProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.ReferencePointKind;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.Status;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoLocalPoi;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoLocalPoiClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoLocalPoiUnavailableException;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatbotPlaceSearchServiceTest {

    private final KakaoLocalPoiClient client = mock(KakaoLocalPoiClient.class);
    private final ChatbotPlaceSearchService service = new ChatbotPlaceSearchService(
            client, new ChatbotPlaceProperties(2000, 2000, 10)
    );

    @Test
    void 중복을_제거하고_기준점_거리순으로_정렬한다() {
        when(client.search(any(), anyDouble(), anyDouble(), anyInt(), anyInt())).thenReturn(List.of(
                poi("far", 37.010, 127.0),
                poi("near", 37.001, 127.0),
                poi("near", 37.001, 127.0)
        ));

        PlaceSearchResult result = service.search(
                FacilityType.MART, 37.0, 127.0, ReferencePointKind.COMPLEX_CENTER, null, null
        );

        assertThat(result.status()).isEqualTo(Status.FOUND);
        assertThat(result.referencePointKind()).isEqualTo(ReferencePointKind.COMPLEX_CENTER);
        assertThat(result.places()).extracting(PlaceSearchResult.Place::placeId)
                .containsExactly("near", "far");
        assertThat(result.places().get(0).distanceMeters()).isBetween(100, 120);
    }

    @Test
    void 기본값과_상한을_적용한다() {
        when(client.search(any(), anyDouble(), anyDouble(), anyInt(), anyInt())).thenReturn(List.of());

        service.search(FacilityType.MART, 37.0, 127.0, ReferencePointKind.CURRENT_LOCATION, null, null);
        verify(client).search(FacilityType.MART, 37.0, 127.0, 2000, 10);

        service.search(FacilityType.BANK, 37.0, 127.0, ReferencePointKind.CURRENT_LOCATION, 50_000, 99);
        verify(client).search(FacilityType.BANK, 37.0, 127.0, 2000, 10);
    }

    @Test
    void 반경_밖_장소는_제외하고_없으면_결과없음이다() {
        when(client.search(any(), anyDouble(), anyDouble(), anyInt(), anyInt()))
                .thenReturn(List.of(poi("out", 37.1, 127.0)));

        PlaceSearchResult result = service.search(
                FacilityType.MART, 37.0, 127.0, ReferencePointKind.CURRENT_LOCATION, 2000, 10
        );

        assertThat(result.status()).isEqualTo(Status.NO_RESULT);
        assertThat(result.places()).isEmpty();
    }

    @Test
    void 쿼터_초과와_장애를_결과없음과_구분한다() {
        when(client.search(eq(FacilityType.MART), anyDouble(), anyDouble(), anyInt(), anyInt()))
                .thenThrow(new KakaoLocalPoiUnavailableException(
                        "quota", KakaoLocalPoiUnavailableException.Reason.QUOTA_EXCEEDED, null));
        when(client.search(eq(FacilityType.BANK), anyDouble(), anyDouble(), anyInt(), anyInt()))
                .thenThrow(new KakaoLocalPoiUnavailableException("down"));

        assertThat(service.search(FacilityType.MART, 37.0, 127.0,
                ReferencePointKind.COMPLEX_CENTER, null, null).status())
                .isEqualTo(Status.QUOTA_EXCEEDED);
        assertThat(service.search(FacilityType.BANK, 37.0, 127.0,
                ReferencePointKind.COMPLEX_CENTER, null, null).status())
                .isEqualTo(Status.PROVIDER_UNAVAILABLE);
    }

    @Test
    void 잘못된_좌표는_거부한다() {
        assertThatThrownBy(() -> service.search(
                FacilityType.MART, 100.0, 127.0, ReferencePointKind.COMPLEX_CENTER, null, null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 설정_검증은_잘못된_값을_거부한다() {
        assertThatThrownBy(() -> new ChatbotPlaceProperties(3000, 2000, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChatbotPlaceProperties(2000, 2000, 16))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChatbotPlaceProperties(2000, 30_000, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static KakaoLocalPoi poi(String id, double latitude, double longitude) {
        return new KakaoLocalPoi(id, id, "카테고리", "주소", latitude, longitude, 0,
                "http://place.map.kakao.com/" + id);
    }
}
