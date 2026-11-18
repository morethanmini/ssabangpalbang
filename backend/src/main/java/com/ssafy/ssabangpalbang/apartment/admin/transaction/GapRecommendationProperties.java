package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 미매칭 묶음 거리 추천 설정({@code apartment.gap-recommendation.*}). 환경변수 없이 기본값으로 동작한다.
 *
 * <ul>
 *   <li>{@code max-distance-meters}(기본 1000, 2026-11-05 사용자 결정 Q3-A): 이 거리(반올림 m) 안 단지만 추천한다. 보정 측정(T-CAL) 뒤 조정.
 *       1 미만이면 기본값을 쓴다.</li>
 *   <li>{@code include-manual}(기본 true, Q5-A): 수동 등록 단지({@code source='MANUAL'})도 후보에 넣는다.</li>
 * </ul>
 */
@Component
@ConfigurationProperties(prefix = "apartment.gap-recommendation")
public class GapRecommendationProperties {

    static final int DEFAULT_MAX_DISTANCE_METERS = 1000;

    private int maxDistanceMeters = DEFAULT_MAX_DISTANCE_METERS;
    private boolean includeManual = true;

    public int getMaxDistanceMeters() {
        return maxDistanceMeters < 1 ? DEFAULT_MAX_DISTANCE_METERS : maxDistanceMeters;
    }

    public void setMaxDistanceMeters(int maxDistanceMeters) {
        this.maxDistanceMeters = maxDistanceMeters;
    }

    public boolean isIncludeManual() {
        return includeManual;
    }

    public void setIncludeManual(boolean includeManual) {
        this.includeManual = includeManual;
    }
}
