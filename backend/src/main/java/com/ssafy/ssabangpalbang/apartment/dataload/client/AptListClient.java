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
 * K-apt 시군구 단지목록 API({@code AptListService4/getSigunguAptList4}, JSON). 정상 응답의 0건(또는 NODATA)만 빈 목록이고,
 * 호출 실패·오류 응답(게이트웨이 오류 봉투 {@code OpenAPI_ServiceResponse}, 결과코드 없음 포함)은
 * {@link ExternalApiException}({@code LIST_FETCH_FAILED})으로 던진다.
 *
 * <p>응답 형식: {@code response.body.items}가 항목 배열(옛 형식 {@code items.item} 배열·단건도 읽는다),
 * {@code response.body.totalCount}가 전체 건수. 읽는 필드는 {@code kaptCode, kaptName, bjdCode, as2, as3}이다.
 * 주소는 {@code dataload.kapt-list-url}(기본 {@link DataLoadProperties#DEFAULT_KAPT_LIST_URL}),
 * 호출 간격은 {@code dataload.kapt-request-delay-ms}다(실거래 API 간격과 별개).
 */
@Component
public class AptListClient {

    private static final String API_NAME = "단지목록 API";
    private static final int PAGE_SIZE = 1000;
    private static final String NO_DATA_RESULT_CODE = "03";

    private final RestTemplate restTemplate;
    private final String serviceKey;
    private final String url;
    private final long delayMs;
    private final AtomicInteger callCount = new AtomicInteger();
    private int lastTotalCount;

    @Autowired
    public AptListClient(
            @Qualifier("publicDataRestTemplate") RestTemplate restTemplate,
            @Value("${public-data.service-key:}") String serviceKey,
            DataLoadProperties properties
    ) {
        this(restTemplate, serviceKey, properties.getKaptRequestDelayMs(), properties.getKaptListUrl());
    }

    public AptListClient(RestTemplate restTemplate, String serviceKey, long delayMs) {
        this(restTemplate, serviceKey, delayMs, DataLoadProperties.DEFAULT_KAPT_LIST_URL);
    }

    public AptListClient(RestTemplate restTemplate, String serviceKey, long delayMs, String url) {
        this.restTemplate = restTemplate;
        this.serviceKey = serviceKey;
        this.delayMs = delayMs;
        this.url = url;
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
            throwIfGatewayError(body, ErrorCode.LIST_FETCH_FAILED, API_NAME);
            String resultCode = resultCode(body);
            if (NO_DATA_RESULT_CODE.equals(resultCode)) {
                return result;
            }
            if (!isNormal(resultCode)) {
                // 결과코드가 없는 응답도 정상으로 보지 않는다(0건으로 바뀌어 구 전체가 비면 안 된다).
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
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(url)
                .queryParam("sigunguCode", sigunguCode)
                .queryParam("pageNo", page)
                .queryParam("numOfRows", PAGE_SIZE);
        return PublicDataUri.build(builder, serviceKey);
    }

    static String resultCode(JsonNode root) {
        return root.path("response").path("header").path("resultCode").asText();
    }

    static boolean isNormal(String resultCode) {
        return "00".equals(resultCode) || "000".equals(resultCode);
    }

    /**
     * 공공데이터포털 게이트웨이 오류 봉투({@code OpenAPI_ServiceResponse.cmmMsgHeader})면
     * {@code returnReasonCode}로 예외를 던진다. 이 봉투는 HTTP 200으로도 오며(예: 04 HTTP_ERROR가 같은 kaptCode에서
     * 정상 응답과 번갈아 옴) {@code response.header}가 없으므로, 먼저 걸러내지 않으면 "데이터 없음"으로 잘못 분류된다.
     * 재시도 여부는 {@link ExternalApiException#resultCode}의 분류(01·02·04·05 재시도, 그 외 즉시 실패)를 따른다.
     */
    static void throwIfGatewayError(JsonNode root, ErrorCode errorCode, String apiName) {
        boolean envelope = root.has("OpenAPI_ServiceResponse")
                || root.findValue("cmmMsgHeader") != null
                || root.findValue("returnReasonCode") != null
                || root.findValue("returnAuthMsg") != null;
        if (!envelope) {
            return;
        }
        JsonNode reasonCode = root.findValue("returnReasonCode");
        String code = reasonCode == null || reasonCode.isNull() ? null : reasonCode.asText().trim();
        throw ExternalApiException.resultCode(errorCode, apiName, code);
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

    /** 적용된 호출 간격(ms). 어느 설정을 쓰는지 테스트에서 확인한다. */
    long delayMs() {
        return delayMs;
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
