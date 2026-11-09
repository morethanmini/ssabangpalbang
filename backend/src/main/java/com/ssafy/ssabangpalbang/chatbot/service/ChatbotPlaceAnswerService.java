package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPlaceProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.ReferencePointKind;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PlaceBody;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PlaceSearchBody;
import com.ssafy.ssabangpalbang.chatbot.integration.ChatbotAnswerRequestedEvent.SearchPoint;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 장소 질문 답변에 붙일 주변 장소를 찾아 저장 형식(JSON)으로 만든다(BE-002).
 *
 * <p>기준점은 「내 위치 기준」 좌표가 있으면 그 좌표(CURRENT_LOCATION), 없으면 단지 좌표(APARTMENT_CENTER)다.
 * 장소 값은 카카오 Local 결과를 그대로 쓴다. 검색이 실패해도 답변은 실패시키지 않고, 결과 없음(NO_RESULT)과
 * 구분되는 재시도 가능 상태(UNAVAILABLE)로 남긴다. 사용자 좌표는 결과·로그 어디에도 넣지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatbotPlaceAnswerService {

    static final String STATUS_FOUND = "FOUND";
    static final String STATUS_NO_RESULT = "NO_RESULT";
    static final String STATUS_UNAVAILABLE = "UNAVAILABLE";
    static final String BASIS_CURRENT_LOCATION = "CURRENT_LOCATION";
    static final String BASIS_APARTMENT_CENTER = "APARTMENT_CENTER";
    static final String PROVIDER = "KAKAO_LOCAL";

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Set<String> KAKAO_PLACE_HOSTS = Set.of("place.map.kakao.com");
    private static final TypeReference<PlaceSearchBody> BODY_TYPE = new TypeReference<>() {
    };

    private final ChatbotPlaceSearchService placeSearchService;
    private final ChatbotPlaceProperties properties;
    private final ApartmentRepository apartmentRepository;
    private final ObjectMapper objectMapper;

    /**
     * 장소 질문이면 검색 결과 JSON, 아니면 null이다. 단지 좌표도 내 위치도 없으면 검색할 기준이 없어 null이다.
     */
    public String searchJson(Long apartmentId, String question, SearchPoint currentLocation, Instant now) {
        Optional<FacilityType> facility = ChatbotPlaceQuestionMatcher.facilityOf(question);
        if (facility.isEmpty()) {
            return null;
        }
        PlaceSearchBody body = search(apartmentId, facility.get(), currentLocation, now);
        if (body == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception exception) {
            log.warn("장소 검색 결과 직렬화에 실패했습니다. apartmentId={}", apartmentId, exception);
            return null;
        }
    }

    /** 저장된 JSON을 응답 형식으로 읽는다. 읽지 못하면 null(장소 카드 없음)이다. */
    public PlaceSearchBody parse(Long messageId, String placesJson) {
        if (placesJson == null || placesJson.isBlank()) {
            return null;
        }
        try {
            PlaceSearchBody body = objectMapper.readValue(placesJson, BODY_TYPE);
            if (body == null || body.status() == null) {
                return null;
            }
            // 저장 규칙과 같은 기준으로 지도 주소를 다시 거른다(카카오맵 장소 페이지만).
            return new PlaceSearchBody(
                    body.status(), body.reason(), body.retryable(), body.facilityType(), body.facilityLabel(),
                    body.locationBasis(), body.radiusMeters(), body.provider(), body.retrievedAt(), body.notice(),
                    body.places().stream()
                            .map(place -> new PlaceBody(
                                    place.placeId(), place.name(), place.category(), place.address(),
                                    place.latitude(), place.longitude(), place.distanceMeters(),
                                    kakaoPlaceUrlOrNull(place.placeUrl())
                            ))
                            .toList()
            );
        } catch (Exception exception) {
            log.warn("장소 검색 결과를 읽지 못했습니다. messageId={}", messageId, exception);
            return null;
        }
    }

    PlaceSearchBody search(Long apartmentId, FacilityType facility, SearchPoint currentLocation, Instant now) {
        double latitude;
        double longitude;
        ReferencePointKind kind;
        if (currentLocation != null) {
            latitude = currentLocation.latitude();
            longitude = currentLocation.longitude();
            kind = ReferencePointKind.CURRENT_LOCATION;
        } else {
            Apartment apartment = apartmentRepository.findById(apartmentId).orElse(null);
            if (apartment == null || apartment.getLatitude() == null || apartment.getLongitude() == null) {
                log.warn("단지 좌표가 없어 장소를 검색하지 않았습니다. apartmentId={}", apartmentId);
                return null;
            }
            latitude = apartment.getLatitude();
            longitude = apartment.getLongitude();
            kind = ReferencePointKind.COMPLEX_CENTER;
        }

        PlaceSearchResult result;
        try {
            result = placeSearchService.search(facility, latitude, longitude, kind, null, null);
        } catch (RuntimeException exception) {
            // 좌표는 남기지 않는다. 예외 종류만 남긴다.
            log.warn(
                    "주변 장소 검색에 실패했습니다. apartmentId={}, facility={}, exception={}",
                    apartmentId,
                    facility,
                    exception.getClass().getSimpleName()
            );
            result = new PlaceSearchResult(PlaceSearchResult.Status.PROVIDER_UNAVAILABLE, kind, List.of());
        }
        return toBody(facility, result, kind, now);
    }

    private PlaceSearchBody toBody(
            FacilityType facility,
            PlaceSearchResult result,
            ReferencePointKind kind,
            Instant now
    ) {
        String status;
        String reason = null;
        switch (result.status()) {
            case FOUND -> status = STATUS_FOUND;
            case NO_RESULT -> status = STATUS_NO_RESULT;
            default -> {
                status = STATUS_UNAVAILABLE;
                reason = result.status().name();
            }
        }
        List<PlaceBody> places = STATUS_FOUND.equals(status)
                ? result.places().stream().map(ChatbotPlaceAnswerService::toPlace).toList()
                : List.of();
        return new PlaceSearchBody(
                status,
                reason,
                STATUS_UNAVAILABLE.equals(status),
                facility.name(),
                ChatbotPlaceQuestionMatcher.labelOf(facility),
                kind == ReferencePointKind.CURRENT_LOCATION ? BASIS_CURRENT_LOCATION : BASIS_APARTMENT_CENTER,
                properties.defaultRadiusMeters(),
                PROVIDER,
                now.atZone(SEOUL).toOffsetDateTime()
                        .truncatedTo(ChronoUnit.SECONDS)
                        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                ChatbotPlaceQuestionMatcher.isSchool(facility) ? PlaceSearchResult.SCHOOL_ASSIGNMENT_NOTICE : null,
                places
        );
    }

    private static PlaceBody toPlace(PlaceSearchResult.Place place) {
        return new PlaceBody(
                place.placeId(),
                place.name(),
                place.category(),
                place.address(),
                place.latitude(),
                place.longitude(),
                place.distanceMeters(),
                kakaoPlaceUrlOrNull(place.placeUrl())
        );
    }

    /** 카카오맵 장소 페이지만 https로 남긴다. 그 밖의 주소는 앱에서 열지 않도록 버린다. */
    static String kakaoPlaceUrlOrNull(String placeUrl) {
        if (placeUrl == null || placeUrl.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(placeUrl.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!(scheme.equals("http") || scheme.equals("https"))
                    || !KAKAO_PLACE_HOSTS.contains(host)
                    || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 80 && uri.getPort() != 443)) {
                return null;
            }
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            return "https://" + host + path;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
