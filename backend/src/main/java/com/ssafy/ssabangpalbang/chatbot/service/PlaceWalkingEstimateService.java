package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.dto.WalkingEstimate;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRoute;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoWalkingRouteUnavailableException;
import com.ssafy.ssabangpalbang.fieldvisit.client.WalkingRoutePoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 단일 목적지까지의 도보 거리·시간을 카카오 보행 경로로 계산한다. 직선거리로 시간을 추정하지 않는다. */
@Slf4j
@Service
public class PlaceWalkingEstimateService {

    private final KakaoWalkingRouteClient routeClient;

    public PlaceWalkingEstimateService(KakaoWalkingRouteClient routeClient) {
        this.routeClient = routeClient;
    }

    public WalkingEstimate estimate(
            double originLatitude, double originLongitude,
            double destinationLatitude, double destinationLongitude
    ) {
        try {
            KakaoWalkingRoute route = routeClient.findSingleRoute(
                    new WalkingRoutePoint(originLatitude, originLongitude),
                    new WalkingRoutePoint(destinationLatitude, destinationLongitude)
            );
            return WalkingEstimate.ok(route.totalDistanceMeters(), route.totalTimeSeconds());
        } catch (KakaoWalkingRouteUnavailableException exception) {
            // 좌표·키가 담길 수 있는 메시지는 남기지 않는다.
            log.warn("도보 경로를 사용할 수 없습니다.");
            return WalkingEstimate.unavailable();
        }
    }
}
