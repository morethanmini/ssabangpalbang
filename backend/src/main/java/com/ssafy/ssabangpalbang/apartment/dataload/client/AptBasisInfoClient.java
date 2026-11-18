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
 * K-apt 기본·상세정보 API({@code AptBasisInfoServiceV5/getAphusBassInfoV5}·{@code getAphusDtlInfoV5}, JSON).
 * 정상 응답에 단지가 없으면 {@link Optional#empty()}, 호출 실패·오류 응답은
 * {@link ExternalApiException}({@code EXTERNAL_API_FAILED})으로 던진다.
 *
 * <p>"단지 없음"은 정상 헤더일 때만이다: NODATA({@code resultCode=03}), 또는 {@code resultCode=00}이면서
 * {@code response.body.item}이 객체가 아니거나 item의 {@code kaptCode}가 비어 있음. 게이트웨이 오류 봉투
 * ({@code OpenAPI_ServiceResponse}, HTTP 200으로도 옴)와 결과코드가 없거나 00·03이 아닌 응답은 예외다. V5는 없는 kaptCode에도 {@code resultCode=00}과 모든 필드가 null인 item을 준다.
 * 수치 필드({@code kaptdaCnt=1297.0}, {@code kaptdPcnt=120})는 숫자로 오며 문자열로 읽어 {@code ApartmentFieldMapper}가 해석한다.
 * 주소는 {@code dataload.kapt-basic-info-url}·{@code dataload.kapt-detail-info-url},
 * 호출 간격은 {@code dataload.kapt-request-delay-ms}다(실거래 API 간격과 별개).
 */
@Component
public class AptBasisInfoClient {

    private static final String API_NAME = "단지정보 API";
    private static final String NO_DATA_RESULT_CODE = "03";

    private final RestTemplate restTemplate;
    private final String serviceKey;
    private final long delayMs;
    private final String basicInfoUrl;
    private final String detailInfoUrl;
    private final AtomicInteger basicCallCount = new AtomicInteger();
    private final AtomicInteger detailCallCount = new AtomicInteger();

    @Autowired
    public AptBasisInfoClient(
            @Qualifier("publicDataRestTemplate") RestTemplate restTemplate,
            @Value("${public-data.service-key:}") String serviceKey,
            DataLoadProperties properties
    ) {
        this(
                restTemplate, serviceKey, properties.getKaptRequestDelayMs(),
                properties.getKaptBasicInfoUrl(), properties.getKaptDetailInfoUrl()
        );
    }

    public AptBasisInfoClient(RestTemplate restTemplate, String serviceKey, long delayMs) {
        this(
                restTemplate, serviceKey, delayMs,
                DataLoadProperties.DEFAULT_KAPT_BASIC_INFO_URL, DataLoadProperties.DEFAULT_KAPT_DETAIL_INFO_URL
        );
    }

    public AptBasisInfoClient(
            RestTemplate restTemplate,
            String serviceKey,
            long delayMs,
            String basicInfoUrl,
            String detailInfoUrl
    ) {
        this.restTemplate = restTemplate;
        this.serviceKey = serviceKey;
        this.delayMs = delayMs;
        this.basicInfoUrl = basicInfoUrl;
        this.detailInfoUrl = detailInfoUrl;
    }

    public Optional<AptBasisInfo> getBasic(String complexCode) {
        return item(basicInfoUrl, complexCode, basicCallCount).map(node -> new AptBasisInfo(
                text(node, "doroJuso"), text(node, "kaptAddr"),
                text(node, "kaptdaCnt"), text(node, "kaptUsedate")
        ));
    }

    public Optional<AptDetailInfo> getDetail(String complexCode) {
        return item(detailInfoUrl, complexCode, detailCallCount).map(node -> new AptDetailInfo(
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
            String url,
            String complexCode,
            AtomicInteger counter
    ) {
        URI uri = AptListClient.PublicDataUri.build(
                UriComponentsBuilder.fromUriString(url)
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
        // 게이트웨이 오류 봉투(HTTP 200 + OpenAPI_ServiceResponse)는 장애다. 단지 없음으로 분류하면 안 된다.
        AptListClient.throwIfGatewayError(root, ErrorCode.EXTERNAL_API_FAILED, API_NAME);
        String resultCode = AptListClient.resultCode(root);
        if (NO_DATA_RESULT_CODE.equals(resultCode)) {
            return Optional.empty();
        }
        if (!AptListClient.isNormal(resultCode)) {
            // 결과코드가 없거나 00·03이 아닌 응답은 장애다. "단지 없음"은 정상 헤더일 때만이다.
            throw ExternalApiException.resultCode(ErrorCode.EXTERNAL_API_FAILED, API_NAME, resultCode);
        }
        JsonNode item = root.path("response").path("body").path("item");
        // V5는 없는 kaptCode에도 resultCode=00과 모든 필드가 null인 item을 준다. kaptCode가 빈 item은 단지 없음이다.
        if (!item.isObject() || text(item, "kaptCode") == null) {
            return Optional.empty();
        }
        return Optional.of(item);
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
}
