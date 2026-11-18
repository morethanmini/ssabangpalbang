package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.ssafy.ssabangpalbang.apartment.dataload.DataLoadProperties;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 국토부 아파트 매매 실거래 API(XML). 정상 응답의 0건(또는 NODATA)만 빈 결과이고,
 * 호출 실패·오류 응답·건수 불일치는 {@link ExternalApiException}({@code EXTERNAL_API_FAILED})으로 던진다.
 *
 * <p>페이지를 끝까지 읽은 뒤 읽은 건수가 {@code totalCount}와 다르면 일부만 읽은 것이므로 실패로 본다.
 * 예외 메시지에는 서비스 키·요청 URL을 넣지 않는다({@link ExternalApiException}).
 * 주소는 {@code dataload.apt-trade-url}(기본 {@link DataLoadProperties#DEFAULT_APT_TRADE_URL}).
 */
@Component
public class AptTradeClient {

    private static final String API_NAME = "실거래 API";
    private static final String USER_AGENT = "ssabangpalbang-dataload/1.0";
    private static final int PAGE_SIZE = 1000;
    // 공공데이터포털 공통 결과코드 NODATA_ERROR. 실거래 API 실제 응답으로는 아직 확인하지 못한 가정이다(160 Ask First).
    private static final String NO_DATA_RESULT_CODE = "03";

    private final RestTemplate restTemplate;
    private final String serviceKey;
    private final long delayMs;
    private final String url;
    private final AtomicInteger callCount = new AtomicInteger();

    @Autowired
    public AptTradeClient(
            @Qualifier("publicDataRestTemplate") RestTemplate restTemplate,
            @Value("${public-data.service-key:}") String serviceKey,
            DataLoadProperties properties
    ) {
        this(restTemplate, serviceKey, properties.getRequestDelayMs(), properties.getAptTradeUrl());
    }

    public AptTradeClient(RestTemplate restTemplate, String serviceKey, long delayMs) {
        this(restTemplate, serviceKey, delayMs, DataLoadProperties.DEFAULT_APT_TRADE_URL);
    }

    public AptTradeClient(RestTemplate restTemplate, String serviceKey, long delayMs, String url) {
        this.restTemplate = restTemplate;
        this.serviceKey = serviceKey;
        this.delayMs = delayMs;
        this.url = url;
    }

    /**
     * 한 지역·계약월의 거래를 모든 페이지({@code numOfRows=1000})에서 읽는다.
     *
     * @throws ExternalApiException 호출 실패, 오류 응답, 응답 해석 실패, 읽은 건수 ≠ {@code totalCount}
     */
    public TradeFetchResult fetch(String lawdCode, String dealYearMonth) {
        List<AptTradeItem> result = new ArrayList<>();
        int totalCount = 0;
        int page = 1;
        while (true) {
            Element root = get(uri(lawdCode, dealYearMonth, page)).getDocumentElement();
            String resultCode = checkResultCode(root);
            if (NO_DATA_RESULT_CODE.equals(resultCode)) {
                break;
            }
            totalCount = totalCount(root);
            int before = result.size();
            NodeList items = root.getElementsByTagName("item");
            for (int index = 0; index < items.getLength(); index++) {
                Node node = items.item(index);
                if (node instanceof Element element) {
                    result.add(toItem(element));
                }
            }
            if (result.size() == before || result.size() >= totalCount) {
                break;
            }
            page++;
        }
        if (result.size() != totalCount) {
            throw ExternalApiException.invalidResponse(
                    ErrorCode.EXTERNAL_API_FAILED, API_NAME,
                    "건수 불일치(totalCount=%d, fetched=%d, pages=%d)".formatted(totalCount, result.size(), page)
            );
        }
        return new TradeFetchResult(result, totalCount, page);
    }

    public int getCallCount() {
        return callCount.get();
    }

    private Document get(URI uri) {
        String xml;
        try {
            callCount.incrementAndGet();
            RequestEntity<Void> request = RequestEntity.get(uri)
                    .accept(MediaType.APPLICATION_XML)
                    .header(HttpHeaders.USER_AGENT, USER_AGENT)
                    .build();
            xml = restTemplate.exchange(request, String.class).getBody();
        } catch (RestClientException exception) {
            // 원본 메시지에는 serviceKey가 포함된 URL이 들어갈 수 있어 안전한 메시지로 바꾼다.
            throw ExternalApiException.from(ErrorCode.EXTERNAL_API_FAILED, API_NAME, exception);
        } finally {
            delay();
        }
        if (xml == null || xml.isBlank()) {
            throw ExternalApiException.invalidResponse(ErrorCode.EXTERNAL_API_FAILED, API_NAME, "빈 응답");
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        } catch (Exception exception) {
            throw ExternalApiException.invalidResponse(
                    ErrorCode.EXTERNAL_API_FAILED, API_NAME,
                    "XML 파싱 실패, exception=" + exception.getClass().getSimpleName()
            );
        }
    }

    /** 정상(00·000) 또는 NODATA면 결과코드를 돌려주고, 그 밖에는 던진다. */
    private String checkResultCode(Element root) {
        // 게이트웨이 오류(한도 초과 22, 미등록 키 30 등)는 OpenAPI_ServiceResponse 봉투로 온다.
        if (text(root, "returnAuthMsg") != null || text(root, "returnReasonCode") != null) {
            throw ExternalApiException.resultCode(
                    ErrorCode.EXTERNAL_API_FAILED, API_NAME, text(root, "returnReasonCode")
            );
        }
        String resultCode = text(root, "resultCode");
        if (resultCode == null) {
            throw ExternalApiException.invalidResponse(
                    ErrorCode.EXTERNAL_API_FAILED, API_NAME, "resultCode 없음"
            );
        }
        if ("00".equals(resultCode) || "000".equals(resultCode) || NO_DATA_RESULT_CODE.equals(resultCode)) {
            return resultCode;
        }
        throw ExternalApiException.resultCode(ErrorCode.EXTERNAL_API_FAILED, API_NAME, resultCode);
    }

    private int totalCount(Element root) {
        String value = text(root, "totalCount");
        try {
            int totalCount = Integer.parseInt(value);
            if (totalCount < 0) {
                throw new NumberFormatException();
            }
            return totalCount;
        } catch (NumberFormatException exception) {
            throw ExternalApiException.invalidResponse(
                    ErrorCode.EXTERNAL_API_FAILED, API_NAME, "totalCount 해석 실패"
            );
        }
    }

    private AptTradeItem toItem(Element item) {
        return new AptTradeItem(
                text(item, "aptNm"), text(item, "aptSeq"),
                text(item, "dealYear"), text(item, "dealMonth"), text(item, "dealDay"),
                text(item, "dealAmount"), text(item, "excluUseAr"), text(item, "floor"),
                text(item, "cdealType"), text(item, "roadNm"),
                text(item, "roadNmBonbun"), text(item, "roadNmBubun"),
                text(item, "sggCd"), text(item, "umdCd"),
                text(item, "aptDong"), text(item, "cdealDay"), text(item, "umdNm"),
                // S15P31F104-207 원문 보관용. 실제 응답 필드명은 공공데이터 키 승인 후 확인한다(BATCH_INGEST 10.7).
                text(item, "jibun"), text(item, "buildYear")
        );
    }

    private String text(Element parent, String tagName) {
        NodeList nodes = parent.getElementsByTagName(tagName);
        if (nodes.getLength() == 0) {
            return null;
        }
        String value = nodes.item(0).getTextContent();
        return value == null || value.isBlank() ? null : value.trim();
    }

    private URI uri(String lawdCode, String dealYearMonth, int page) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(url)
                .queryParam("LAWD_CD", lawdCode)
                .queryParam("DEAL_YMD", dealYearMonth)
                .queryParam("pageNo", page)
                .queryParam("numOfRows", PAGE_SIZE);
        return AptListClient.PublicDataUri.build(builder, serviceKey);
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
