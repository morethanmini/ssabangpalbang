package com.ssafy.ssabangpalbang.chatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPlaceProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.ReferencePointKind;
import com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult;
import com.ssafy.ssabangpalbang.chatbot.dto.WalkingEstimate;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PlaceBody;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse.PlaceSearchBody;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.service.LocationLedgerUnavailableException;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageRecorder;
import com.ssafy.ssabangpalbang.moderation.text.AiOutputModerationPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 장소 질문 답변에 붙일 주변 장소를 찾아 저장 형식(JSON)으로 만든다(BE-002).
 *
 * <p>기준점은 「내 위치 기준」 원점이 있으면 그 원점(CURRENT_LOCATION), 없으면 단지 좌표(APARTMENT_CENTER)다.
 * 장소 값은 카카오 Local 결과를 그대로 쓴다. 검색이 실패해도 답변은 실패시키지 않고, 결과 없음(NO_RESULT)과
 * 구분되는 재시도 가능 상태(UNAVAILABLE)로 남긴다.
 *
 * <p><b>내 위치 보호(P2-7)</b>: 장소 좌표와 정밀 거리를 여러 곳 함께 남기면 삼변측량으로 원점을 되찾을 수 있다.
 * 그래서 내 위치 기준이면 카카오 호출 전에 원점을 약 {@value #GRID_METERS}m 격자의 중심으로 바꾸고, 저장·응답
 * 거리는 그 격자 중심 기준 {@value #DISTANCE_ROUNDING_METERS}m 단위로 반올림한다. 같은 격자 안의 사용자는 같은
 * 결과를 받으므로 저장값으로는 격자보다 작게 위치를 좁힐 수 없다. 단지 중심 기준(공개 좌표)은 그대로 둔다.
 * 사용자 원좌표는 결과·로그 어디에도 넣지 않는다.
 *
 * <p><b>도보 거리·시간(BE-003)</b>: 단지 중심 기준일 때만 가까운 {@value #WALKING_TOP_N}곳에 카카오 도보 경로를
 * 조회해 {@code walking*} 필드로 따로 남긴다. 직선거리({@code distanceMeters})는 도보 값으로 쓰지 않는다.
 * 내 위치 기준은 원점이 격자 중심이라 도보 시간 오차가 커서 제공하지 않는다({@code NOT_PROVIDED}).
 * 경로 폴리라인은 저장하지 않는다.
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
    static final int GRID_METERS = 500;
    static final int DISTANCE_ROUNDING_METERS = 100;
    static final int WALKING_TOP_N = 3;
    static final String WALKING_NOT_PROVIDED = "NOT_PROVIDED";
    static final String WALKING_NOT_REQUESTED = "NOT_REQUESTED";

    private static final double METERS_PER_LATITUDE_DEGREE = 111_320.0;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Set<String> KAKAO_PLACE_HOSTS = Set.of("place.map.kakao.com");

    private final ChatbotPlaceSearchService placeSearchService;
    private final ChatbotPlaceProperties properties;
    private final ApartmentRepository apartmentRepository;
    private final ObjectMapper objectMapper;
    private final LocationUsageRecorder locationUsageRecorder;
    private final PlaceWalkingEstimateService walkingEstimateService;
    private final AiOutputModerationPolicy aiOutputModerationPolicy;

    /**
     * 장소 질문이면 검색 결과 JSON, 아니면 null이다. 단지 좌표도 내 위치도 없으면 검색할 기준이 없어 null이다.
     */
    public String searchJson(Long apartmentId, String question, PlaceSearchOrigin currentLocation, Instant now) {
        Optional<FacilityType> facility = ChatbotPlaceQuestionMatcher.facilityOf(question);
        if (facility.isEmpty()) {
            return null;
        }
        StoredSearch stored = search(apartmentId, facility.get(), currentLocation, now);
        if (stored == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(stored);
        } catch (Exception exception) {
            log.warn("장소 검색 결과 직렬화에 실패했습니다. apartmentId={}", apartmentId, exception);
            return null;
        }
    }

    /**
     * 장소 검색에 넘겼던 내 위치를 쓰지 못하고 버렸을 때(AI 답변 실패·재시도로 좌표 폐기) 원장에 남긴다.
     * 기록하지 못해도 답변 처리에는 영향이 없다.
     */
    public void recordDiscardedLocation(PlaceSearchOrigin origin) {
        if (origin != null) {
            recordLedger(origin, LocationUsageOutcome.RECEIVED_UNUSED);
        }
    }

    /** 저장된 JSON을 응답 형식으로 읽는다. 읽지 못하면 null(장소 카드 없음)이다. */
    public PlaceSearchBody parse(Long messageId, String placesJson) {
        if (placesJson == null || placesJson.isBlank()) {
            return null;
        }
        try {
            StoredSearch stored = objectMapper.readValue(placesJson, StoredSearch.class);
            return stored == null || stored.status() == null ? null : stored.toBody();
        } catch (Exception exception) {
            log.warn("장소 검색 결과를 읽지 못했습니다. messageId={}", messageId, exception);
            return null;
        }
    }

    StoredSearch search(Long apartmentId, FacilityType facility, PlaceSearchOrigin currentLocation, Instant now) {
        double latitude;
        double longitude;
        ReferencePointKind kind;
        // 사용자 위치(격자 중심)를 외부 검색에 쓰기 직전에 원장을 남긴다(BE-032). 원장을 남기지 못하면
        // 홈 날씨와 같이 사용자 위치를 버리고 단지 중심으로 찾는다(기록 없는 위치 이용을 만들지 않는다).
        boolean useCurrentLocation = currentLocation != null
                && recordLedger(currentLocation, LocationUsageOutcome.USED);
        if (useCurrentLocation) {
            double[] cell = gridCenter(currentLocation.latitude(), currentLocation.longitude());
            latitude = cell[0];
            longitude = cell[1];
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
        return toStored(facility, result, kind, latitude, longitude, now);
    }

    /**
     * 위도는 약 500m 간격, 경도는 그 격자 행의 위도에서 약 500m 간격으로 나눈 칸의 중심을 돌려준다.
     * 같은 칸 안의 좌표는 항상 같은 값이 된다.
     */
    static double[] gridCenter(double latitude, double longitude) {
        double latStep = GRID_METERS / METERS_PER_LATITUDE_DEGREE;
        double latCenter = (Math.floor(latitude / latStep) + 0.5) * latStep;
        latCenter = Math.max(-89.0, Math.min(89.0, latCenter));
        double lngStep = GRID_METERS / (METERS_PER_LATITUDE_DEGREE * Math.cos(Math.toRadians(latCenter)));
        double lngCenter = (Math.floor(longitude / lngStep) + 0.5) * lngStep;
        lngCenter = Math.max(-180.0, Math.min(180.0, lngCenter));
        return new double[]{latCenter, lngCenter};
    }

    static int roundDistance(int distanceMeters) {
        return (int) (Math.round(distanceMeters / (double) DISTANCE_ROUNDING_METERS) * DISTANCE_ROUNDING_METERS);
    }

    /** 원장을 남겼으면 true다. 실패하면 false(실패 로그는 기록기가 남긴다). */
    private boolean recordLedger(PlaceSearchOrigin origin, LocationUsageOutcome outcome) {
        try {
            locationUsageRecorder.record(
                    origin.memberId(),
                    LocationUsagePurpose.CHATBOT_LOCATION,
                    outcome,
                    null,
                    null
            );
            return true;
        } catch (LocationLedgerUnavailableException ignored) {
            // 답변 처리에는 영향이 없다(실패 로그는 기록기가 남긴다).
            return false;
        }
    }

    private StoredSearch toStored(
            FacilityType facility,
            PlaceSearchResult result,
            ReferencePointKind kind,
            double originLatitude,
            double originLongitude,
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
        boolean current = kind == ReferencePointKind.CURRENT_LOCATION;
        List<StoredPlace> places = new ArrayList<>();
        // AI-014 P11-D3: 장소 이름에 금칙어(메신저 초대 링크·불법 홍보)가 있는 카드는 보여 주지 않는다. 다른 카드는 그대로다.
        List<PlaceSearchResult.Place> shown = STATUS_FOUND.equals(status)
                ? result.places().stream().filter(place -> !aiOutputModerationPolicy.isHarmful(place.name())).toList()
                : List.of();
        if (STATUS_FOUND.equals(status) && shown.isEmpty()) {
            status = STATUS_NO_RESULT;
        }
        if (STATUS_FOUND.equals(status)) {
            // 장애·쿼터 초과가 한 번 나면 남은 장소는 호출하지 않고 같은 상태로 둔다. 답변 생성 트랜잭션
            // (메시지 행 잠금·커넥션) 안에서 실패할 호출을 연달아 기다리지 않기 위해서다.
            WalkingEstimate.Status stopStatus = null;
            for (PlaceSearchResult.Place place : shown) {
                WalkingEstimate walking = null;
                String walkingStatus;
                if (current) {
                    walkingStatus = WALKING_NOT_PROVIDED;
                } else if (places.size() >= WALKING_TOP_N) {
                    walkingStatus = WALKING_NOT_REQUESTED;
                } else if (stopStatus != null) {
                    walkingStatus = stopStatus.name();
                } else {
                    walking = walkingOf(originLatitude, originLongitude, place);
                    walkingStatus = walking.status().name();
                    if (walking.status() == WalkingEstimate.Status.ROUTE_UNAVAILABLE
                            || walking.status() == WalkingEstimate.Status.QUOTA_EXCEEDED) {
                        stopStatus = walking.status();
                    }
                }
                places.add(toStoredPlace(place, current, walkingStatus, walking));
            }
        }
        return new StoredSearch(
                status,
                reason,
                STATUS_UNAVAILABLE.equals(status),
                facility.name(),
                ChatbotPlaceQuestionMatcher.labelOf(facility),
                current ? BASIS_CURRENT_LOCATION : BASIS_APARTMENT_CENTER,
                properties.defaultRadiusMeters(),
                current ? DISTANCE_ROUNDING_METERS : null,
                PROVIDER,
                now.atZone(SEOUL).toOffsetDateTime()
                        .truncatedTo(ChronoUnit.SECONDS)
                        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                ChatbotPlaceQuestionMatcher.isSchool(facility) ? PlaceSearchResult.SCHOOL_ASSIGNMENT_NOTICE : null,
                places
        );
    }

    /** 단지 좌표(공개 정보)에서 장소까지의 도보 경로다. 실패해도 장소 카드는 그대로 남긴다. */
    private WalkingEstimate walkingOf(
            double originLatitude, double originLongitude, PlaceSearchResult.Place place
    ) {
        try {
            WalkingEstimate estimate = walkingEstimateService.estimate(
                    originLatitude, originLongitude, place.latitude(), place.longitude()
            );
            return estimate == null ? WalkingEstimate.unavailable() : estimate;
        } catch (RuntimeException exception) {
            log.warn("도보 경로 계산에 실패했습니다. exception={}", exception.getClass().getSimpleName());
            return WalkingEstimate.unavailable();
        }
    }

    private static StoredPlace toStoredPlace(
            PlaceSearchResult.Place place,
            boolean roundDistance,
            String walkingStatus,
            WalkingEstimate walking
    ) {
        boolean ok = walking != null && walking.status() == WalkingEstimate.Status.OK;
        return new StoredPlace(
                place.placeId(),
                place.name(),
                place.category(),
                place.address(),
                place.latitude(),
                place.longitude(),
                roundDistance ? roundDistance(place.distanceMeters()) : place.distanceMeters(),
                kakaoPlaceUrlOrNull(place.placeUrl()),
                walkingStatus,
                ok ? walking.distanceMeters() : null,
                ok ? walking.durationSeconds() : null,
                ok ? walking.displayMinutes() : null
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

    /**
     * {@code chatbot_message.places_json} 저장 형식이다. 응답 DTO와 분리해 두어 응답을 바꿔도 저장된 행을
     * 계속 읽을 수 있다. 키 이름은 응답과 같다.
     */
    record StoredSearch(
            String status,
            String reason,
            boolean retryable,
            String facilityType,
            String facilityLabel,
            String locationBasis,
            Integer radiusMeters,
            Integer distanceRoundingMeters,
            String provider,
            String retrievedAt,
            String notice,
            List<StoredPlace> places
    ) {
        StoredSearch {
            places = places == null ? List.of() : List.copyOf(places);
        }

        /** 지도 주소는 저장 규칙과 같은 기준(카카오맵 장소 페이지만)으로 다시 거른다. */
        PlaceSearchBody toBody() {
            return new PlaceSearchBody(
                    status, reason, retryable, facilityType, facilityLabel, locationBasis, radiusMeters,
                    distanceRoundingMeters, provider, retrievedAt, notice,
                    places.stream()
                            .map(place -> new PlaceBody(
                                    place.placeId(), place.name(), place.category(), place.address(),
                                    place.latitude(), place.longitude(), place.distanceMeters(),
                                    kakaoPlaceUrlOrNull(place.placeUrl()),
                                    place.walkingStatus(), place.walkingDistanceMeters(),
                                    place.walkingDurationSeconds(), place.walkingMinutes()
                            ))
                            .toList()
            );
        }
    }

    record StoredPlace(
            String placeId,
            String name,
            String category,
            String address,
            double latitude,
            double longitude,
            int distanceMeters,
            String placeUrl,
            String walkingStatus,
            Integer walkingDistanceMeters,
            Integer walkingDurationSeconds,
            Integer walkingMinutes
    ) {
    }
}
