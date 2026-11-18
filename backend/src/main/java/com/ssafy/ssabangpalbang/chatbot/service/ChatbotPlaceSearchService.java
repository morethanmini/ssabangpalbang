package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPlaceProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.ReferencePointKind;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.Status;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoLocalPoi;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoLocalPoiClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.KakaoLocalPoiUnavailableException;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import com.ssafy.ssabangpalbang.fieldvisit.geo.GeoDistanceCalculator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 기준 좌표 주변 장소를 실제 카카오 검색 결과로만 돌려준다. 기준 좌표는 로그에 남기지 않는다. */
@Service
@EnableConfigurationProperties(ChatbotPlaceProperties.class)
public class ChatbotPlaceSearchService {

    private final KakaoLocalPoiClient client;
    private final ChatbotPlaceProperties properties;

    public ChatbotPlaceSearchService(
            KakaoLocalPoiClient client,
            ChatbotPlaceProperties properties
    ) {
        this.client = client;
        this.properties = properties;
    }

    /** radiusMeters·limit이 null이면 기본값, 상한을 넘으면 상한으로 줄인다. */
    public PlaceSearchResult search(
            FacilityType facilityType,
            double latitude,
            double longitude,
            ReferencePointKind referencePointKind,
            Integer radiusMeters,
            Integer limit
    ) {
        if (facilityType == null || referencePointKind == null
                || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                || latitude < -90 || latitude > 90
                || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("장소 검색 입력이 올바르지 않습니다.");
        }
        int radius = radiusMeters == null
                ? properties.defaultRadiusMeters()
                : Math.max(1, Math.min(radiusMeters, properties.maxRadiusMeters()));
        int max = limit == null
                ? properties.maxResults()
                : Math.max(1, Math.min(limit, properties.maxResults()));
        List<KakaoLocalPoi> pois;
        try {
            pois = client.search(facilityType, latitude, longitude, radius, max);
        } catch (KakaoLocalPoiUnavailableException exception) {
            return new PlaceSearchResult(
                    exception.reason() == KakaoLocalPoiUnavailableException.Reason.QUOTA_EXCEEDED
                            ? Status.QUOTA_EXCEEDED
                            : Status.PROVIDER_UNAVAILABLE,
                    referencePointKind,
                    List.of()
            );
        }
        Map<String, PlaceSearchResult.Place> unique = new LinkedHashMap<>();
        pois.stream()
                .map(poi -> toPlace(poi, latitude, longitude))
                .filter(place -> place.distanceMeters() <= radius)
                .sorted(Comparator.comparingInt(PlaceSearchResult.Place::distanceMeters)
                        .thenComparing(PlaceSearchResult.Place::placeId))
                .forEach(place -> unique.putIfAbsent(place.placeId(), place));
        List<PlaceSearchResult.Place> places = unique.values().stream().limit(max).toList();
        return new PlaceSearchResult(
                places.isEmpty() ? Status.NO_RESULT : Status.FOUND,
                referencePointKind,
                places
        );
    }

    private static PlaceSearchResult.Place toPlace(
            KakaoLocalPoi poi,
            double latitude,
            double longitude
    ) {
        return new PlaceSearchResult.Place(
                poi.id(),
                poi.name(),
                poi.categoryName(),
                poi.address(),
                poi.latitude(),
                poi.longitude(),
                GeoDistanceCalculator.distanceMeters(
                        latitude, longitude, poi.latitude(), poi.longitude()
                ),
                poi.placeUrl()
        );
    }
}
