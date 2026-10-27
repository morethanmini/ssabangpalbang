package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.ssafy.ssabangpalbang.apartment.dataload.DataLoadProperties;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 실거래 API 클라이언트 계약(S15P31F104-160). 응답은 모두 가짜 값으로 만든 XML 픽스처이며 실제 API를 호출하지 않는다.
 */
class AptTradeClientTest {

    private static final MediaType XML_UTF_8 =
            new MediaType("application", "xml", StandardCharsets.UTF_8);
    // 실제 키가 아닌 테스트 전용 가짜 값
    private static final String FAKE_SERVICE_KEY = "fake-trade-service-key-0000";

    private MockRestServiceServer server;
    private AptTradeClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new AptTradeClient(restTemplate, FAKE_SERVICE_KEY, 0);
    }

    @Test
    void 정상_응답의_새_필드까지_파싱하고_대문자_요청_파라미터를_쓴다() {
        server.expect(requestTo(allOf(
                        containsString("LAWD_CD=11680"),
                        containsString("DEAL_YMD=202609"),
                        containsString("pageNo=1"),
                        containsString("numOfRows=1000")
                )))
                .andExpect(header("User-Agent", "ssabangpalbang-dataload/1.0"))
                .andExpect(header("Accept", MediaType.APPLICATION_XML_VALUE))
                .andRespond(withSuccess(response(1, canceledItem()), XML_UTF_8));

        TradeFetchResult result = client.fetch("11680", "202609");

        assertThat(result.totalCount()).isEqualTo(1);
        assertThat(result.pageCount()).isEqualTo(1);
        assertThat(result.items()).singleElement().satisfies(trade -> {
            assertThat(trade.aptName()).isEqualTo("백육십테스트아파트");
            assertThat(trade.aptSeq()).isEqualTo("11680-9160");
            assertThat(trade.dealAmount()).isEqualTo("285,000");
            assertThat(trade.exclusiveArea()).isEqualTo("84.9612");
            assertThat(trade.roadName()).isEqualTo("백육십로");
            assertThat(trade.roadMainNumber()).isEqualTo("00160");
            assertThat(trade.aptDong()).isEqualTo("101");
            assertThat(trade.cancellationType()).isEqualTo("O");
            assertThat(trade.cancellationDay()).isEqualTo("26.09.20");
            assertThat(trade.legalDongName()).isEqualTo("역삼동");
            assertThat(trade.sigunguCode()).isEqualTo("11680");
            assertThat(trade.legalDongCode()).isEqualTo("10100");
        });
        server.verify();
    }

    @Test
    void 기본_주소와_설정한_주소로_호출한다() {
        server.expect(requestTo(startsWith(
                        "https://apis.data.go.kr/1613000/RTMSDataSvcAptTradeDev/getRTMSDataSvcAptTradeDev?")))
                .andRespond(withSuccess(response(0, ""), XML_UTF_8));
        assertThat(client.fetch("11680", "202609").totalCount()).isZero();
        server.verify();

        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer configuredServer = MockRestServiceServer.bindTo(restTemplate).build();
        AptTradeClient configured = new AptTradeClient(
                restTemplate, FAKE_SERVICE_KEY, 0, "https://example.test/RTMSDataSvcAptTradeDev2/getTrade2"
        );
        configuredServer.expect(requestTo(startsWith("https://example.test/RTMSDataSvcAptTradeDev2/getTrade2?")))
                .andRespond(withSuccess(response(0, ""), XML_UTF_8));
        assertThat(configured.fetch("11680", "202609").totalCount()).isZero();
        configuredServer.verify();
    }

    @Test
    void 호출_간격은_K_apt_간격이_아니라_request_delay_ms를_쓴다() {
        DataLoadProperties properties = new DataLoadProperties();
        properties.setRequestDelayMs(7);
        properties.setKaptRequestDelayMs(2500);

        AptTradeClient configured = new AptTradeClient(new RestTemplate(), FAKE_SERVICE_KEY, properties);

        assertThat(configured.delayMs()).isEqualTo(7);
    }

    @Test
    void 공백뿐인_필드는_null이다() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess(response(1, item(1)), XML_UTF_8));

        TradeFetchResult result = client.fetch("11680", "202609");

        assertThat(result.items()).singleElement().satisfies(trade -> {
            assertThat(trade.cancellationType()).isNull();
            assertThat(trade.cancellationDay()).isNull();
            assertThat(trade.aptDong()).isNull();
        });
    }

    @Test
    void totalCount가_1350이면_2페이지를_읽는다() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess(response(1350, items(1, 1000)), XML_UTF_8));
        server.expect(requestTo(containsString("pageNo=2")))
                .andRespond(withSuccess(response(1350, items(1001, 350)), XML_UTF_8));

        TradeFetchResult result = client.fetch("11680", "202609");

        assertThat(result.items()).hasSize(1350);
        assertThat(result.totalCount()).isEqualTo(1350);
        assertThat(result.pageCount()).isEqualTo(2);
        server.verify();
    }

    @Test
    void 두_번째_페이지가_0건이라_건수가_모자라면_예외다() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess(response(1350, items(1, 1000)), XML_UTF_8));
        server.expect(requestTo(containsString("pageNo=2")))
                .andRespond(withSuccess(response(1350, ""), XML_UTF_8));

        ExternalApiException exception = fetchFailure();

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getMessage()).contains("건수 불일치").contains("totalCount=1350").contains("fetched=1000");
        server.verify();
    }

    @Test
    void 받은_건수가_totalCount보다_많아도_예외다() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess(response(1, items(1, 2)), XML_UTF_8));

        assertThat(fetchFailure().getMessage()).contains("건수 불일치");
    }

    @Test
    void totalCount가_0이면_빈_결과이고_페이지는_1이다() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess(response(0, ""), XML_UTF_8));

        TradeFetchResult result = client.fetch("11680", "202609");

        assertThat(result.items()).isEmpty();
        assertThat(result.totalCount()).isZero();
        assertThat(result.pageCount()).isEqualTo(1);
        server.verify();
    }

    @Test
    void NODATA_결과코드_03은_빈_결과다() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess("""
                        <response><header><resultCode>03</resultCode><resultMsg>NODATA_ERROR</resultMsg></header></response>
                        """, XML_UTF_8));

        TradeFetchResult result = client.fetch("11680", "202609");

        assertThat(result.items()).isEmpty();
        assertThat(result.pageCount()).isEqualTo(1);
        server.verify();
    }

    @Test
    void 키_오류_resultCode_30은_재시도하지_않는_예외다() {
        server.expect(requestTo(containsString("serviceKey=" + FAKE_SERVICE_KEY)))
                .andRespond(withSuccess("""
                        <response><header><resultCode>30</resultCode></header></response>
                        """, XML_UTF_8));

        ExternalApiException exception = fetchFailure();

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getMessage()).contains("resultCode=30").doesNotContain(FAKE_SERVICE_KEY);
    }

    @Test
    void 게이트웨이_한도_초과_봉투_22는_재시도하지_않는_예외다() {
        server.expect(requestTo(containsString("LAWD_CD=11680")))
                .andRespond(withSuccess("""
                        <OpenAPI_ServiceResponse><cmmMsgHeader>
                          <errMsg>SERVICE ERROR</errMsg>
                          <returnAuthMsg>LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR</returnAuthMsg>
                          <returnReasonCode>22</returnReasonCode>
                        </cmmMsgHeader></OpenAPI_ServiceResponse>
                        """, XML_UTF_8));

        ExternalApiException exception = fetchFailure();

        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getMessage()).contains("resultCode=22");
    }

    @ParameterizedTest
    @ValueSource(strings = {"01", "02", "04", "05"})
    void 일시_장애_결과코드는_재시도_대상이다(String resultCode) {
        server.expect(requestTo(containsString("LAWD_CD=11680")))
                .andRespond(withSuccess(
                        "<response><header><resultCode>" + resultCode + "</resultCode></header></response>",
                        XML_UTF_8
                ));

        assertThat(fetchFailure().isRetryable()).isTrue();
    }

    @Test
    void resultCode가_없으면_예외다() {
        server.expect(requestTo(containsString("LAWD_CD=11680")))
                .andRespond(withSuccess("<response><body></body></response>", XML_UTF_8));

        ExternalApiException exception = fetchFailure();

        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getMessage()).contains("resultCode 없음");
    }

    @Test
    void totalCount가_없으면_예외다() {
        server.expect(requestTo(containsString("LAWD_CD=11680")))
                .andRespond(withSuccess(
                        "<response><header><resultCode>000</resultCode></header><body><items/></body></response>",
                        XML_UTF_8
                ));

        assertThat(fetchFailure().getMessage()).contains("totalCount");
    }

    @Test
    void HTTP_5xx는_재시도_대상_4xx는_아니다() {
        server.expect(requestTo(containsString("LAWD_CD=11680"))).andRespond(withServerError());
        ExternalApiException serverError = fetchFailure();
        assertThat(serverError.isRetryable()).isTrue();
        assertThat(serverError.getHttpStatus()).isEqualTo(500);

        server.reset();
        server.expect(requestTo(containsString("LAWD_CD=11680"))).andRespond(withBadRequest());
        assertThat(fetchFailure().isRetryable()).isFalse();
    }

    @Test
    void 타임아웃은_재시도_대상이고_메시지와_원인에_서비스_키가_없다() {
        // RestTemplate이 IOException을 요청 URL(serviceKey 포함)이 든 ResourceAccessException으로 감싼다.
        server.expect(requestTo(containsString("serviceKey=" + FAKE_SERVICE_KEY)))
                .andRespond(request -> {
                    throw new SocketTimeoutException("Read timed out");
                });

        ExternalApiException exception = fetchFailure();

        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getCause()).isNull();
        assertThat(exception.getMessage())
                .contains("실거래 API 호출 실패")
                .contains("ResourceAccessException")
                .contains("SocketTimeoutException")
                .doesNotContain(FAKE_SERVICE_KEY)
                .doesNotContain("serviceKey");
    }

    @Test
    void XML_파싱_실패는_예외_종류만_남긴다() {
        server.expect(requestTo(containsString("LAWD_CD=11680")))
                .andRespond(withSuccess("<response><header>", XML_UTF_8));

        ExternalApiException exception = fetchFailure();

        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getCause()).isNull();
        assertThat(exception.getMessage()).contains("XML 파싱 실패").contains("SAXParseException")
                .doesNotContain(FAKE_SERVICE_KEY);
    }

    @Test
    void 빈_본문은_예외다() {
        server.expect(requestTo(containsString("LAWD_CD=11680")))
                .andRespond(withSuccess("", XML_UTF_8));

        assertThat(fetchFailure().getMessage()).contains("빈 응답");
    }

    private ExternalApiException fetchFailure() {
        return catchThrowableOfType(ExternalApiException.class, () -> client.fetch("11680", "202609"));
    }

    private String response(int totalCount, String items) {
        return """
                <response>
                  <header><resultCode>000</resultCode><resultMsg>OK</resultMsg></header>
                  <body><items>%s</items><numOfRows>1000</numOfRows><pageNo>1</pageNo><totalCount>%d</totalCount></body>
                </response>
                """.formatted(items, totalCount);
    }

    private String items(int startSequence, int size) {
        StringBuilder builder = new StringBuilder();
        for (int sequence = startSequence; sequence < startSequence + size; sequence++) {
            builder.append(item(sequence));
        }
        return builder.toString();
    }

    private String item(int sequence) {
        return """
                <item>
                  <aptDong> </aptDong><aptNm>가짜단지%1$d</aptNm><aptSeq>11680-T%1$d</aptSeq>
                  <cdealDay> </cdealDay><cdealType> </cdealType>
                  <dealAmount>100,000</dealAmount><dealDay>4</dealDay><dealMonth>9</dealMonth><dealYear>2026</dealYear>
                  <excluUseAr>59.4</excluUseAr><floor>2</floor>
                  <roadNm>백육십로</roadNm><roadNmBonbun>%1$05d</roadNmBonbun><roadNmBubun>00000</roadNmBubun>
                  <sggCd>11680</sggCd><umdCd>10100</umdCd><umdNm>역삼동</umdNm>
                </item>
                """.formatted(sequence);
    }

    private String canceledItem() {
        return """
                <item>
                  <aptDong>101</aptDong><aptNm>백육십테스트아파트</aptNm><aptSeq>11680-9160</aptSeq>
                  <buildYear>2005</buildYear><cdealDay>26.09.20</cdealDay><cdealType>O</cdealType>
                  <dealAmount>285,000</dealAmount><dealDay>15</dealDay><dealMonth>9</dealMonth><dealYear>2026</dealYear>
                  <dealingGbn>중개거래</dealingGbn><excluUseAr>84.9612</excluUseAr><floor>12</floor>
                  <rgstDate> </rgstDate><roadNm>백육십로</roadNm>
                  <roadNmBonbun>00160</roadNmBonbun><roadNmBubun>00000</roadNmBubun>
                  <sggCd>11680</sggCd><umdCd>10100</umdCd><umdNm>역삼동</umdNm>
                </item>
                """;
    }
}
