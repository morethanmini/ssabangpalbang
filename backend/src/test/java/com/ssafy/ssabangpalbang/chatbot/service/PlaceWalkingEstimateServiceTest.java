package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.dto.WalkingEstimate;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRoute;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteUnavailableException;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlaceWalkingEstimateServiceTest {

    private final KakaoWalkingRouteClient client = mock(KakaoWalkingRouteClient.class);
    private final PlaceWalkingEstimateService service = new PlaceWalkingEstimateService(client);

    @ParameterizedTest
    @CsvSource({"0,0", "1,1", "59,1", "60,1", "61,2", "301,6"})
    void 초를_분으로_올림해_표시하고_원본_초와_거리를_유지한다(int seconds, int minutes) {
        when(client.findSingleRoute(any(), any())).thenReturn(route(420, seconds));

        WalkingEstimate estimate = service.estimate(37.0, 127.0, 37.1, 127.1);

        assertThat(estimate.status()).isEqualTo(WalkingEstimate.Status.OK);
        assertThat(estimate.distanceMeters()).isEqualTo(420);
        assertThat(estimate.durationSeconds()).isEqualTo(seconds);
        assertThat(estimate.displayMinutes()).isEqualTo(minutes);
    }

    @Test
    void 경로_조회가_실패하면_시간을_추정하지_않고_ROUTE_UNAVAILABLE을_돌려준다() {
        when(client.findSingleRoute(any(), any()))
                .thenThrow(new KakaoWalkingRouteUnavailableException("실패"));

        WalkingEstimate estimate = service.estimate(37.0, 127.0, 37.1, 127.1);

        assertThat(estimate.status()).isEqualTo(WalkingEstimate.Status.ROUTE_UNAVAILABLE);
        assertThat(estimate.distanceMeters()).isZero();
        assertThat(estimate.durationSeconds()).isZero();
        assertThat(estimate.displayMinutes()).isZero();
    }

    private static KakaoWalkingRoute route(int distance, int seconds) {
        return new KakaoWalkingRoute(
                distance, seconds, List.of(new KakaoWalkingRoute.Leg(distance, seconds)),
                JsonNodeFactory.instance.objectNode()
        );
    }
}
