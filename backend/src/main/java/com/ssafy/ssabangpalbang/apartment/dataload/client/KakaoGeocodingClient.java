package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.apartment.dataload.DataLoadProperties;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.Coordinate;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.GeocodingCandidate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 카카오 주소 검색 API. 검색 결과가 없거나 좌표를 해석할 수 없으면 {@link Optional#empty()},
 * 호출 실패는 {@link ExternalApiException}({@code EXTERNAL_API_FAILED})으로 던진다.
 * {@link #findCandidates(String, int)}는 관리자 수동 등록(S15P31F104-223)·미매칭 거리 추천용으로 후보 여러 개와 법정동코드,
 * 건물명({@code road_address.building_name}, 참고용)을 돌려준다.
 */
@Component
public class KakaoGeocodingClient {

    private static final String API_NAME = "카카오 주소검색 API";
    private static final String URL = "https://dapi.kakao.com/v2/local/search/address.json";
    // 카카오 주소 검색 size 최대값
    private static final int MAX_PAGE_SIZE = 30;

    private final RestTemplate restTemplate;
    private final String apiKey;
    private final long delayMs;
    private final AtomicInteger callCount = new AtomicInteger();

    @Autowired
    public KakaoGeocodingClient(
            @Qualifier("publicDataRestTemplate") RestTemplate restTemplate,
            @Value("${kakao.rest-api-key:}") String apiKey,
            DataLoadProperties properties
    ) {
        this(restTemplate, apiKey, properties.getRequestDelayMs());
    }

    public KakaoGeocodingClient(RestTemplate restTemplate, String apiKey, long delayMs) {
        this.restTemplate = restTemplate;
        this.apiKey = apiKey;
        this.delayMs = delayMs;
    }

    public Optional<Coordinate> find(String address) {
        if (address == null || address.isBlank()) {
            return Optional.empty();
        }
        JsonNode documents = search(address, null);
        if (documents == null || !documents.isArray() || documents.isEmpty()) {
            return Optional.empty();
        }
        JsonNode first = documents.get(0);
        try {
            return Optional.of(new Coordinate(
                    Double.valueOf(first.path("x").asText()),
                    Double.valueOf(first.path("y").asText())
            ));
        } catch (NumberFormatException exception) {
            return Optional.empty();
        }
    }

    /**
     * 주소 검색 결과를 최대 {@code limit}건(1~{@value #MAX_PAGE_SIZE}) 돌려준다. 좌표를 해석할 수 없는 결과는 뺀다.
     * 결과가 없으면 빈 목록이다.
     */
    public List<GeocodingCandidate> findCandidates(String address, int limit) {
        if (address == null || address.isBlank()) {
            return List.of();
        }
        int size = Math.max(1, Math.min(limit, MAX_PAGE_SIZE));
        JsonNode documents = search(address, size);
        if (documents == null || !documents.isArray() || documents.isEmpty()) {
            return List.of();
        }
        List<GeocodingCandidate> candidates = new ArrayList<>();
        for (JsonNode document : documents) {
            if (candidates.size() >= size) {
                break;
            }
            Double longitude;
            Double latitude;
            try {
                longitude = Double.valueOf(document.path("x").asText());
                latitude = Double.valueOf(document.path("y").asText());
            } catch (NumberFormatException exception) {
                continue;
            }
            JsonNode jibun = document.path("address");
            JsonNode road = document.path("road_address");
            candidates.add(new GeocodingCandidate(
                    text(road, "address_name"),
                    text(jibun, "address_name"),
                    text(jibun, "b_code"),
                    longitude,
                    latitude,
                    text(road, "building_name")
            ));
        }
        return List.copyOf(candidates);
    }

    public int getCallCount() {
        return callCount.get();
    }

    /** @param size 카카오 {@code size} 파라미터. null이면 보내지 않는다(기본 10건) */
    private JsonNode search(String address, Integer size) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(URL)
                .queryParam("query", address);
        if (size != null) {
            builder.queryParam("size", size);
        }
        URI uri = builder.build().encode().toUri();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, "KakaoAK " + apiKey);
        ResponseEntity<JsonNode> response;
        try {
            callCount.incrementAndGet();
            response = restTemplate.exchange(
                    uri, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class
            );
        } catch (RestClientException exception) {
            throw ExternalApiException.from(ErrorCode.EXTERNAL_API_FAILED, API_NAME, exception);
        } finally {
            delay();
        }
        return response.getBody() == null ? null : response.getBody().path("documents");
    }

    private static String text(JsonNode node, String field) {
        String value = node.path(field).asText("");
        return value.isBlank() ? null : value.trim();
    }

    private void delay() {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
