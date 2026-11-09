package com.ssafy.ssabangpalbang.chatbot.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.ssafy.ssabangpalbang.chatbot.dto.WalkingEstimate;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRoute;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteUnavailableException;
import com.ssafy.ssabangpalbang.fieldvisit.client.WalkingRoutePoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 단일 목적지까지의 도보 거리·시간을 카카오 보행 경로로 계산한다. 직선거리로 시간을 추정하지 않는다.
 *
 * <p>카카오맵 도보 경로 무료 쿼터는 앱 기준 일 1,000건이고 임장 경로 생성과 같은 쿼터를 쓴다
 * (privateDocs provider-check-20261109). 챗봇이 쿼터를 모두 쓰지 않도록 일일 호출 예산을 두고,
 * 같은 좌표 쌍은 캐시한다. 예산은 인스턴스 메모리 기준이며 서울 자정에 초기화된다.</p>
 */
@Slf4j
@Service
public class PlaceWalkingEstimateService {

    static final int DEFAULT_DAILY_BUDGET = 300;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Duration CACHE_TTL = Duration.ofDays(7);
    private static final long CACHE_MAX_SIZE = 10_000;

    private final KakaoWalkingRouteClient routeClient;
    private final Clock clock;
    private final int dailyBudget;
    private final Cache<RouteKey, WalkingEstimate> cache = Caffeine.newBuilder()
            .expireAfterWrite(CACHE_TTL)
            .maximumSize(CACHE_MAX_SIZE)
            .build();

    private LocalDate budgetDate;
    private int usedToday;

    public PlaceWalkingEstimateService(KakaoWalkingRouteClient routeClient) {
        this(routeClient, Clock.system(SEOUL), DEFAULT_DAILY_BUDGET);
    }

    @Autowired
    public PlaceWalkingEstimateService(
            KakaoWalkingRouteClient routeClient,
            Clock clock,
            @Value("${ssabangpalbang.chatbot.place-walking.daily-budget:"
                    + DEFAULT_DAILY_BUDGET + "}") int dailyBudget
    ) {
        this.routeClient = routeClient;
        this.clock = clock;
        this.dailyBudget = Math.max(0, dailyBudget);
    }

    public WalkingEstimate estimate(
            double originLatitude, double originLongitude,
            double destinationLatitude, double destinationLongitude
    ) {
        RouteKey key = new RouteKey(
                originLatitude, originLongitude, destinationLatitude, destinationLongitude
        );
        WalkingEstimate cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        if (!reserveBudget()) {
            return WalkingEstimate.failed(WalkingEstimate.Status.QUOTA_EXCEEDED);
        }
        WalkingEstimate estimate = fetch(key);
        // 경로 있음·경로 없음은 좌표가 같으면 결과도 같다. 일시 장애·쿼터는 캐시하지 않는다.
        if (estimate.status() == WalkingEstimate.Status.OK
                || estimate.status() == WalkingEstimate.Status.NO_ROUTE) {
            cache.put(key, estimate);
        }
        return estimate;
    }

    private WalkingEstimate fetch(RouteKey key) {
        try {
            KakaoWalkingRoute route = routeClient.findSingleRoute(
                    new WalkingRoutePoint(key.originLatitude(), key.originLongitude()),
                    new WalkingRoutePoint(key.destinationLatitude(), key.destinationLongitude())
            );
            return WalkingEstimate.ok(route.totalDistanceMeters(), route.totalTimeSeconds());
        } catch (KakaoWalkingRouteUnavailableException exception) {
            // 좌표·키가 담길 수 있는 메시지는 남기지 않는다. 원인 분류만 남긴다.
            log.warn("도보 경로를 사용할 수 없습니다. reason={}", exception.reason());
            return WalkingEstimate.failed(switch (exception.reason()) {
                case NO_ROUTE -> WalkingEstimate.Status.NO_ROUTE;
                case QUOTA_EXCEEDED -> WalkingEstimate.Status.QUOTA_EXCEEDED;
                case UNAVAILABLE -> WalkingEstimate.Status.ROUTE_UNAVAILABLE;
            });
        }
    }

    private synchronized boolean reserveBudget() {
        LocalDate today = LocalDate.now(clock.withZone(SEOUL));
        if (!today.equals(budgetDate)) {
            budgetDate = today;
            usedToday = 0;
        }
        if (usedToday >= dailyBudget) {
            return false;
        }
        usedToday++;
        return true;
    }

    private record RouteKey(
            double originLatitude,
            double originLongitude,
            double destinationLatitude,
            double destinationLongitude
    ) {
        @Override
        public String toString() {
            return "RouteKey[redacted]";
        }
    }
}
