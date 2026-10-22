package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.apartment.dataload.DataLoadProperties;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.Coordinate;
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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 카카오 주소 검색 API. 검색 결과가 없거나 좌표를 해석할 수 없으면 {@link Optional#empty()},
 * 호출 실패는 {@link ExternalApiException}({@code EXTERNAL_API_FAILED})으로 던진다.
 */
@Component
public class KakaoGeocodingClient {

    private static final String API_NAME = "카카오 주소검색 API";
    private static final String URL = "https://dapi.kakao.com/v2/local/search/address.json";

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
        URI uri = UriComponentsBuilder.fromUriString(URL)
                .queryParam("query", address)
                .build().encode().toUri();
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
        JsonNode documents = response.getBody() == null
                ? null : response.getBody().path("documents");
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

    public int getCallCount() {
        return callCount.get();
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
