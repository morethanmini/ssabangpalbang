package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.dto.WalkingEstimate;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRoute;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteUnavailableException;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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

    @ParameterizedTest
    @CsvSource({
            "NO_ROUTE,NO_ROUTE",
            "QUOTA_EXCEEDED,QUOTA_EXCEEDED",
            "UNAVAILABLE,ROUTE_UNAVAILABLE"
    })
    void 실패_원인을_상태로_구분하고_거리와_시간은_비운다(
            KakaoWalkingRouteUnavailableException.Reason reason,
            WalkingEstimate.Status expected
    ) {
        when(client.findSingleRoute(any(), any()))
                .thenThrow(new KakaoWalkingRouteUnavailableException("실패", reason));

        WalkingEstimate estimate = service.estimate(37.0, 127.0, 37.1, 127.1);

        assertThat(estimate.status()).isEqualTo(expected);
        assertThat(estimate.distanceMeters()).isZero();
        assertThat(estimate.durationSeconds()).isZero();
        assertThat(estimate.displayMinutes()).isZero();
    }

    @Test
    void 같은_좌표_쌍의_성공과_경로_없음은_캐시해_다시_호출하지_않는다() {
        when(client.findSingleRoute(any(), any())).thenReturn(route(420, 301));
        service.estimate(37.0, 127.0, 37.1, 127.1);
        WalkingEstimate second = service.estimate(37.0, 127.0, 37.1, 127.1);

        assertThat(second.durationSeconds()).isEqualTo(301);
        verify(client, times(1)).findSingleRoute(any(), any());

        when(client.findSingleRoute(any(), any())).thenThrow(new KakaoWalkingRouteUnavailableException(
                "없음", KakaoWalkingRouteUnavailableException.Reason.NO_ROUTE
        ));
        service.estimate(37.0, 127.0, 37.9, 127.9);
        assertThat(service.estimate(37.0, 127.0, 37.9, 127.9).status())
                .isEqualTo(WalkingEstimate.Status.NO_ROUTE);
        verify(client, times(2)).findSingleRoute(any(), any());
    }

    @Test
    void 일시_장애와_쿼터_초과는_캐시하지_않고_다음에_다시_호출한다() {
        when(client.findSingleRoute(any(), any()))
                .thenThrow(new KakaoWalkingRouteUnavailableException("실패"))
                .thenReturn(route(100, 90));

        assertThat(service.estimate(37.0, 127.0, 37.1, 127.1).status())
                .isEqualTo(WalkingEstimate.Status.ROUTE_UNAVAILABLE);
        assertThat(service.estimate(37.0, 127.0, 37.1, 127.1).status())
                .isEqualTo(WalkingEstimate.Status.OK);
        verify(client, times(2)).findSingleRoute(any(), any());
    }

    @Test
    void 일일_예산을_넘으면_호출하지_않고_다음_날_초기화한다() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-09T14:00:00Z"));
        PlaceWalkingEstimateService budgeted = new PlaceWalkingEstimateService(client, clock, 2);
        when(client.findSingleRoute(any(), any())).thenReturn(route(100, 60));

        assertThat(budgeted.estimate(37.0, 127.0, 37.1, 127.1).status())
                .isEqualTo(WalkingEstimate.Status.OK);
        assertThat(budgeted.estimate(37.0, 127.0, 37.2, 127.2).status())
                .isEqualTo(WalkingEstimate.Status.OK);
        assertThat(budgeted.estimate(37.0, 127.0, 37.3, 127.3).status())
                .isEqualTo(WalkingEstimate.Status.QUOTA_EXCEEDED);
        // 캐시에 있는 좌표는 예산과 무관하게 돌려준다.
        assertThat(budgeted.estimate(37.0, 127.0, 37.1, 127.1).status())
                .isEqualTo(WalkingEstimate.Status.OK);
        verify(client, times(2)).findSingleRoute(any(), any());

        // 2026-11-09T15:00Z = 서울 11-10 00:00 → 예산 초기화
        clock.set(Instant.parse("2026-11-09T15:00:00Z"));
        assertThat(budgeted.estimate(37.0, 127.0, 37.3, 127.3).status())
                .isEqualTo(WalkingEstimate.Status.OK);
        verify(client, times(3)).findSingleRoute(any(), any());
    }

    @Test
    void 예산이_0이면_외부_호출을_하지_않는다() {
        PlaceWalkingEstimateService disabled = new PlaceWalkingEstimateService(
                client, Clock.systemUTC(), 0
        );

        assertThat(disabled.estimate(37.0, 127.0, 37.1, 127.1).status())
                .isEqualTo(WalkingEstimate.Status.QUOTA_EXCEEDED);
        verify(client, never()).findSingleRoute(any(), any());
    }

    @Test
    void 카카오가_쿼터_초과를_알리면_서울_자정까지_더_호출하지_않는다() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-09T14:00:00Z"));
        PlaceWalkingEstimateService budgeted = new PlaceWalkingEstimateService(client, clock, 100);
        when(client.findSingleRoute(any(), any()))
                .thenThrow(new KakaoWalkingRouteUnavailableException(
                        "429", KakaoWalkingRouteUnavailableException.Reason.QUOTA_EXCEEDED
                ))
                .thenReturn(route(100, 60));

        assertThat(budgeted.estimate(37.0, 127.0, 37.1, 127.1).status())
                .isEqualTo(WalkingEstimate.Status.QUOTA_EXCEEDED);
        assertThat(budgeted.estimate(37.0, 127.0, 37.2, 127.2).status())
                .isEqualTo(WalkingEstimate.Status.QUOTA_EXCEEDED);
        verify(client, times(1)).findSingleRoute(any(), any());

        clock.set(Instant.parse("2026-11-09T15:00:00Z"));
        assertThat(budgeted.estimate(37.0, 127.0, 37.2, 127.2).status())
                .isEqualTo(WalkingEstimate.Status.OK);
        verify(client, times(2)).findSingleRoute(any(), any());
    }

    @Test
    void 같은_좌표_쌍을_동시에_물으면_외부_호출은_한_번이다() throws Exception {
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        when(client.findSingleRoute(any(), any())).thenAnswer(invocation -> {
            entered.countDown();
            release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return route(300, 240);
        });
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> service.estimate(37.0, 127.0, 37.1, 127.1));
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second = pool.submit(() -> service.estimate(37.0, 127.0, 37.1, 127.1));
            Thread.sleep(100);
            release.countDown();

            assertThat(first.get(5, java.util.concurrent.TimeUnit.SECONDS).durationSeconds()).isEqualTo(240);
            assertThat(second.get(5, java.util.concurrent.TimeUnit.SECONDS).durationSeconds()).isEqualTo(240);
            verify(client, times(1)).findSingleRoute(any(), any());
        } finally {
            pool.shutdownNow();
        }
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void set(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            MutableClock parent = this;
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return zone;
                }

                @Override
                public Clock withZone(ZoneId other) {
                    return parent.withZone(other);
                }

                @Override
                public Instant instant() {
                    return parent.instant;
                }
            };
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private static KakaoWalkingRoute route(int distance, int seconds) {
        return new KakaoWalkingRoute(
                distance, seconds, List.of(new KakaoWalkingRoute.Leg(distance, seconds)),
                JsonNodeFactory.instance.objectNode()
        );
    }
}
