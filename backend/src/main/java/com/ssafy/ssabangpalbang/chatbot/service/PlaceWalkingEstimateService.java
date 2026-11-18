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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 단일 목적지까지의 도보 거리·시간을 카카오 보행 경로로 계산한다. 직선거리로 시간을 추정하지 않는다.
 *
 * <p>카카오맵 도보 경로 무료 쿼터는 앱 기준 일 1,000건이고 임장 경로 생성과 같은 쿼터를 쓴다
 * (privateDocs provider-check-20261109). 챗봇이 쿼터를 모두 쓰지 않도록 일일 호출 예산을 두고,
 * 같은 좌표 쌍은 캐시한다. 카카오가 429(쿼터 초과)를 돌려주면 그날(서울 자정까지) 예산을 소진한 것으로 보고
 * 더 호출하지 않는다. 예산·캐시는 <b>인스턴스 메모리 기준</b>이라 재시작하면 초기화되고 인스턴스끼리 합산되지
 * 않으며, 회원별 상한은 없다(후속: 회원별 상한·공유 카운터).</p>
 *
 * <p><b>로그 주의</b>: {@link KakaoWalkingRouteUnavailableException}의 cause에는 요청 URL(출발·도착 좌표)과
 * 응답 본문이 담길 수 있다. 예외 객체나 스택을 로그에 넘기지 말고 원인 분류({@code reason})만 남긴다.</p>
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
    /** 같은 좌표 쌍을 동시에 물으면 외부 호출을 한 번만 하고 나머지는 그 결과를 기다린다. */
    private final ConcurrentMap<RouteKey, CompletableFuture<WalkingEstimate>> inFlight =
            new ConcurrentHashMap<>();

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
        CompletableFuture<WalkingEstimate> mine = new CompletableFuture<>();
        CompletableFuture<WalkingEstimate> running = inFlight.putIfAbsent(key, mine);
        if (running != null) {
            // 같은 좌표 쌍을 먼저 조회 중인 요청의 결과를 쓴다(예산도 한 번만 쓴다).
            return running.join();
        }
        WalkingEstimate estimate = WalkingEstimate.unavailable();
        try {
            WalkingEstimate again = cache.getIfPresent(key);
            if (again != null) {
                estimate = again;
            } else if (!reserveBudget()) {
                estimate = WalkingEstimate.failed(WalkingEstimate.Status.QUOTA_EXCEEDED);
            } else {
                estimate = fetch(key);
                // 경로 있음·경로 없음은 좌표가 같으면 결과도 같다. 일시 장애·쿼터는 캐시하지 않는다.
                if (estimate.status() == WalkingEstimate.Status.OK
                        || estimate.status() == WalkingEstimate.Status.NO_ROUTE) {
                    cache.put(key, estimate);
                }
            }
            return estimate;
        } finally {
            mine.complete(estimate);
            inFlight.remove(key, mine);
        }
    }

    private WalkingEstimate fetch(RouteKey key) {
        try {
            KakaoWalkingRoute route = routeClient.findSingleRoute(
                    new WalkingRoutePoint(key.originLatitude(), key.originLongitude()),
                    new WalkingRoutePoint(key.destinationLatitude(), key.destinationLongitude())
            );
            return WalkingEstimate.ok(route.totalDistanceMeters(), route.totalTimeSeconds());
        } catch (KakaoWalkingRouteUnavailableException exception) {
            // 예외·스택은 남기지 않는다(cause에 좌표 URL·응답 본문이 있을 수 있다). 원인 분류만 남긴다.
            log.warn("도보 경로를 사용할 수 없습니다. reason={}", exception.reason());
            return WalkingEstimate.failed(switch (exception.reason()) {
                case NO_ROUTE -> WalkingEstimate.Status.NO_ROUTE;
                case QUOTA_EXCEEDED -> {
                    exhaustBudgetForToday();
                    yield WalkingEstimate.Status.QUOTA_EXCEEDED;
                }
                case UNAVAILABLE -> WalkingEstimate.Status.ROUTE_UNAVAILABLE;
            });
        }
    }

    private synchronized boolean reserveBudget() {
        rollOverIfNewDay();
        if (usedToday >= dailyBudget) {
            return false;
        }
        usedToday++;
        return true;
    }

    /** 카카오가 쿼터 초과를 알렸으면 서울 자정까지 더 호출하지 않는다. */
    private synchronized void exhaustBudgetForToday() {
        rollOverIfNewDay();
        usedToday = Math.max(usedToday, dailyBudget);
    }

    private void rollOverIfNewDay() {
        LocalDate today = LocalDate.now(clock.withZone(SEOUL));
        if (!today.equals(budgetDate)) {
            budgetDate = today;
            usedToday = 0;
        }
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
