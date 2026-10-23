package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.apartment.dataload.DataLoadProperties;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptBasisInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptDetailInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * K-apt 기본·상세정보 API. 정상 응답에 item이 없거나 NODATA면 {@link Optional#empty()},
 * 호출 실패·오류 응답은 {@link ExternalApiException}({@code EXTERNAL_API_FAILED})으로 던진다.
 */
@Component
public class AptBasisInfoClient {

    private static final String API_NAME = "단지정보 API";
    private static final String BASE_URL = "https://apis.data.go.kr/1613000/AptBasisInfoServiceV4/";
    private static final String NO_DATA_RESULT_CODE = "03";

    private final RestTemplate restTemplate;
    private final String serviceKey;
    private final long delayMs;
    private final AtomicInteger basicCallCount = new AtomicInteger();
    private final AtomicInteger detailCallCount = new AtomicInteger();

    @Autowired
    public AptBasisInfoClient(
            @Qualifier("publicDataRestTemplate") RestTemplate restTemplate,
            @Value("${public-data.service-key:}") String serviceKey,
            DataLoadProperties properties
    ) {
        this(restTemplate, serviceKey, properties.getRequestDelayMs());
    }

    public AptBasisInfoClient(RestTemplate restTemplate, String serviceKey, long delayMs) {
        this.restTemplate = restTemplate;
        this.serviceKey = serviceKey;
        this.delayMs = delayMs;
    }

    public Optional<AptBasisInfo> getBasic(String complexCode) {
        return item("getAphusBassInfoV4", complexCode, basicCallCount).map(node -> new AptBasisInfo(
                text(node, "doroJuso"), text(node, "kaptAddr"),
                text(node, "kaptdaCnt"), text(node, "kaptUsedate")
        ));
    }

    public Optional<AptDetailInfo> getDetail(String complexCode) {
        return item("getAphusDtlInfoV4", complexCode, detailCallCount).map(node -> new AptDetailInfo(
                text(node, "kaptdPcnt"), text(node, "kaptdPcntu")
        ));
    }

    public int getBasicCallCount() {
        return basicCallCount.get();
    }

    public int getDetailCallCount() {
        return detailCallCount.get();
    }

    private Optional<JsonNode> item(
            String endpoint,
            String complexCode,
            AtomicInteger counter
    ) {
        URI uri = AptListClient.PublicDataUri.build(
                UriComponentsBuilder.fromUriString(BASE_URL + endpoint)
                        .queryParam("kaptCode", complexCode),
                serviceKey
        );
        JsonNode root;
        try {
            counter.incrementAndGet();
            root = restTemplate.getForObject(uri, JsonNode.class);
        } catch (RestClientException exception) {
            // 원본 메시지에는 serviceKey가 포함된 URL이 들어갈 수 있다.
            throw ExternalApiException.from(ErrorCode.EXTERNAL_API_FAILED, API_NAME, exception);
        } finally {
            delay();
        }
        if (root == null) {
            // 빈 본문은 "단지 없음"이 아니라 장애다(결손으로 바꾸면 구 전체가 BASIC_INFO_NOT_FOUND로 쌓인다).
            throw ExternalApiException.invalidResponse(ErrorCode.EXTERNAL_API_FAILED, API_NAME, "빈 응답");
        }
        String resultCode = AptListClient.resultCode(root);
        if (NO_DATA_RESULT_CODE.equals(resultCode)) {
            return Optional.empty();
        }
        if (AptListClient.isError(resultCode)) {
            throw ExternalApiException.resultCode(ErrorCode.EXTERNAL_API_FAILED, API_NAME, resultCode);
        }
        JsonNode item = root.path("response").path("body").path("item");
        return item.isObject() ? Optional.of(item) : Optional.empty();
    }

    private String text(JsonNode node, String field) {
        String value = node.path(field).asText(null);
        return value == null || value.isBlank() ? null : value;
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
