package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.apartment.dataload.DataLoadProperties;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * K-apt 시군구 단지목록 API. 정상 응답의 0건(또는 NODATA)만 빈 목록이고,
 * 호출 실패·오류 응답은 {@link ExternalApiException}({@code LIST_FETCH_FAILED})으로 던진다.
 */
@Component
public class AptListClient {

    private static final String API_NAME = "단지목록 API";
    private static final String URL =
            "https://apis.data.go.kr/1613000/AptListService3/getSigunguAptList3";
    private static final int PAGE_SIZE = 1000;
    private static final String NO_DATA_RESULT_CODE = "03";

    private final RestTemplate restTemplate;
    private final String serviceKey;
    private final long delayMs;
    private final AtomicInteger callCount = new AtomicInteger();
    private int lastTotalCount;

    @Autowired
    public AptListClient(
            @Qualifier("publicDataRestTemplate") RestTemplate restTemplate,
            @Value("${public-data.service-key:}") String serviceKey,
            DataLoadProperties properties
    ) {
        this(restTemplate, serviceKey, properties.getRequestDelayMs());
    }

    public AptListClient(RestTemplate restTemplate, String serviceKey, long delayMs) {
        this.restTemplate = restTemplate;
        this.serviceKey = serviceKey;
        this.delayMs = delayMs;
    }

    public List<AptListItem> findBySigunguCode(String sigunguCode) {
        List<AptListItem> result = new ArrayList<>();
        lastTotalCount = 0;
        int page = 1;
        while (true) {
            JsonNode body = get(uri(sigunguCode, page));
            if (body == null) {
                throw ExternalApiException.invalidResponse(ErrorCode.LIST_FETCH_FAILED, API_NAME, "빈 응답");
            }
            String resultCode = resultCode(body);
            if (NO_DATA_RESULT_CODE.equals(resultCode)) {
                return result;
            }
            if (isError(resultCode)) {
                throw ExternalApiException.resultCode(ErrorCode.LIST_FETCH_FAILED, API_NAME, resultCode);
            }
            JsonNode responseBody = body.path("response").path("body");
            lastTotalCount = responseBody.path("totalCount").asInt(0);
            int before = result.size();
            JsonNode itemsNode = responseBody.path("items");
            JsonNode itemNode = itemsNode.isArray() ? itemsNode : itemsNode.path("item");
            if (itemNode.isArray()) {
                itemNode.forEach(node -> result.add(toItem(node)));
            } else if (itemNode.isObject()) {
                result.add(toItem(itemNode));
            }
            if (result.size() == before || result.size() >= lastTotalCount) {
                break;
            }
            page++;
        }
        return result;
    }

    public int getLastTotalCount() {
        return lastTotalCount;
    }

    public int getCallCount() {
        return callCount.get();
    }

    private JsonNode get(URI uri) {
        try {
            callCount.incrementAndGet();
            return restTemplate.getForObject(uri, JsonNode.class);
        } catch (RestClientException exception) {
            // 원본 메시지에는 serviceKey가 포함된 URL이 들어갈 수 있다.
            throw ExternalApiException.from(ErrorCode.LIST_FETCH_FAILED, API_NAME, exception);
        } finally {
            delay();
        }
    }

    private URI uri(String sigunguCode, int page) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(URL)
                .queryParam("sigunguCode", sigunguCode)
                .queryParam("pageNo", page)
                .queryParam("numOfRows", PAGE_SIZE);
        return PublicDataUri.build(builder, serviceKey);
    }

    static String resultCode(JsonNode root) {
        return root.path("response").path("header").path("resultCode").asText();
    }

    static boolean isError(String resultCode) {
        return !resultCode.isBlank() && !"00".equals(resultCode) && !"000".equals(resultCode);
    }

    private AptListItem toItem(JsonNode node) {
        return new AptListItem(
                text(node, "kaptCode"), text(node, "kaptName"), text(node, "bjdCode"),
                text(node, "as2"), text(node, "as3")
        );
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

    static final class PublicDataUri {

        private PublicDataUri() {
        }

        static URI build(UriComponentsBuilder builder, String serviceKey) {
            if (serviceKey != null && serviceKey.matches(".*%[0-9A-Fa-f]{2}.*")) {
                String query = builder.build().getQuery();
                return URI.create(builder.replaceQuery(null).build().toUriString()
                        + "?serviceKey=" + serviceKey + "&" + query);
            }
            return builder.queryParam("serviceKey", serviceKey).build().encode().toUri();
        }
    }
}
