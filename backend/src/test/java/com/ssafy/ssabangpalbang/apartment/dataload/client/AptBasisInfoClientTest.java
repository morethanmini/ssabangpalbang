package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.ssafy.ssabangpalbang.apartment.dataload.DataLoadProperties;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AptBasisInfoClientTest {

    private static final String SERVICE_KEY = "basis-test-key";

    private MockRestServiceServer server;
    private AptBasisInfoClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new AptBasisInfoClient(restTemplate, SERVICE_KEY, 0);
    }

    @Test
    void callsV5OperationsByDefault() {
        server.expect(requestTo(startsWith(
                        "https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusBassInfoV5?")))
                .andExpect(queryParam("kaptCode", "A99915801"))
                .andRespond(withSuccess(fixture("kapt-basic-info-v5.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(
                        "https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusDtlInfoV5?")))
                .andExpect(queryParam("kaptCode", "A99915801"))
                .andRespond(withSuccess(fixture("kapt-detail-info-v5.json"), MediaType.APPLICATION_JSON));

        assertThat(client.getBasic("A99915801")).isPresent();
        assertThat(client.getDetail("A99915801")).isPresent();
        server.verify();
    }

    @Test
    void usesKaptRequestDelayNotTradeDelay() {
        DataLoadProperties properties = new DataLoadProperties();
        properties.setRequestDelayMs(7);
        properties.setKaptRequestDelayMs(2500);

        AptBasisInfoClient configured = new AptBasisInfoClient(new RestTemplate(), SERVICE_KEY, properties);

        assertThat(configured.delayMs()).isEqualTo(2500);
    }

    @Test
    void usesConfiguredUrls() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer configuredServer = MockRestServiceServer.bindTo(restTemplate).build();
        AptBasisInfoClient configured = new AptBasisInfoClient(
                restTemplate, SERVICE_KEY, 0,
                "https://example.test/AptBasisInfoServiceV9/getAphusBassInfoV9",
                "https://example.test/AptBasisInfoServiceV9/getAphusDtlInfoV9"
        );
        configuredServer.expect(requestTo(startsWith("https://example.test/AptBasisInfoServiceV9/getAphusBassInfoV9?")))
                .andRespond(withSuccess(fixture("kapt-basic-info-v5.json"), MediaType.APPLICATION_JSON));
        configuredServer.expect(requestTo(startsWith("https://example.test/AptBasisInfoServiceV9/getAphusDtlInfoV9?")))
                .andRespond(withSuccess(fixture("kapt-detail-info-v5.json"), MediaType.APPLICATION_JSON));

        assertThat(configured.getBasic("A99915801")).isPresent();
        assertThat(configured.getDetail("A99915801")).isPresent();
        configuredServer.verify();
    }

    @Test
    void parsesV5BasicInfo() {
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess(fixture("kapt-basic-info-v5.json"), MediaType.APPLICATION_JSON));

        assertThat(client.getBasic("A99915801")).hasValueSatisfying(basic -> {
            assertThat(basic.doroJuso()).isEqualTo("서울특별시 강남구 백오십팔로 15");
            assertThat(basic.kaptAddr()).isEqualTo("서울특별시 강남구 역삼동 999-1 백오십팔테스트아파트");
            // V5는 세대수를 숫자(1297.0)로 준다. 문자열로 읽고 ApartmentFieldMapper가 정수로 바꾼다.
            assertThat(basic.kaptdaCnt()).isEqualTo("1297.0");
            assertThat(basic.kaptUsedate()).isEqualTo("20050301");
        });
        server.verify();
    }

    @Test
    void parsesV5DetailInfo() {
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess(fixture("kapt-detail-info-v5.json"), MediaType.APPLICATION_JSON));

        assertThat(client.getDetail("A99915801")).hasValueSatisfying(detail -> {
            assertThat(detail.kaptdPcnt()).isEqualTo("100");
            assertThat(detail.kaptdPcntu()).isEqualTo("1200");
        });
        server.verify();
    }

    @Test
    void readsNullAndBlankV5FieldsAsNull() {
        // 실제 응답 형식: 값이 없는 필드는 JSON null 또는 공백 문자열(" ")로 온다.
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess("""
                        {"response":{"body":{"item":{"kaptCode":"A99915801","kaptName":"백오십팔테스트아파트",
                          "kaptAddr":" ","kaptdaCnt":null,"doroJuso":null,"kaptUsedate":""}},
                          "header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."}}}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess("""
                        {"response":{"body":{"item":{"kaptCode":"A99915801","kaptdPcnt":null,"kaptdPcntu":null}},
                          "header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getBasic("A99915801")).hasValueSatisfying(basic -> {
            assertThat(basic.doroJuso()).isNull();
            assertThat(basic.kaptAddr()).isNull();
            assertThat(basic.kaptdaCnt()).isNull();
            assertThat(basic.kaptUsedate()).isNull();
        });
        assertThat(client.getDetail("A99915801")).hasValueSatisfying(detail -> {
            assertThat(detail.kaptdPcnt()).isNull();
            assertThat(detail.kaptdPcntu()).isNull();
        });
        server.verify();
    }

    @Test
    void returnsEmptyWhenV5ItemFieldsAreAllNull() {
        // V5는 없는 kaptCode에도 resultCode=00과 모든 필드가 null인 item을 준다 → 단지 없음.
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess(fixture("kapt-basic-info-v5-not-found.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess(fixture("kapt-detail-info-v5-not-found.json"), MediaType.APPLICATION_JSON));

        assertThat(client.getBasic("A99999999")).isEmpty();
        assertThat(client.getDetail("A99999999")).isEmpty();
        server.verify();
    }

    @Test
    void returnsEmptyWhenItemIsMissing() {
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"00"},"body":{"item":""}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getBasic("A1001")).isEmpty();
        server.verify();
    }

    @Test
    void throwsOnEmptyBody() {
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.getBasic("A1001")
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        server.verify();
    }

    @Test
    void returnsEmptyOnNoDataResultCode() {
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"03"}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getDetail("A1001")).isEmpty();
        server.verify();
    }

    @Test
    void throwsOnErrorResultCode() {
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"22"}}}
                        """, MediaType.APPLICATION_JSON));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.getBasic("A1001")
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        assertThat(exception.isRetryable()).isFalse();
        server.verify();
    }

    @Test
    void gatewayErrorEnvelope04IsRetryableFailureNotMissingComplex() {
        // 리허설 실측: V5가 HTTP 200으로 OpenAPI_ServiceResponse 봉투(04 HTTP_ERROR)를 주고, 같은 kaptCode가 곧 정상으로 돌아온다.
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess(fixture("kapt-gateway-error-04.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess(fixture("kapt-gateway-error-04.json"), MediaType.APPLICATION_JSON));

        ExternalApiException basic = catchThrowableOfType(
                ExternalApiException.class, () -> client.getBasic("A99915801")
        );
        ExternalApiException detail = catchThrowableOfType(
                ExternalApiException.class, () -> client.getDetail("A99915801")
        );

        for (ExternalApiException exception : new ExternalApiException[]{basic, detail}) {
            assertThat(exception).isNotNull();
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
            assertThat(exception.isRetryable()).isTrue();
            assertThat(exception.getMessage()).contains("resultCode=04")
                    .doesNotContain("serviceKey").doesNotContain(SERVICE_KEY);
        }
        server.verify();
    }

    @Test
    void gatewayErrorEnvelope30FailsImmediately() {
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess(fixture("kapt-gateway-error-30.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess(fixture("kapt-gateway-error-30.json"), MediaType.APPLICATION_JSON));

        ExternalApiException basic = catchThrowableOfType(
                ExternalApiException.class, () -> client.getBasic("A99915801")
        );
        ExternalApiException detail = catchThrowableOfType(
                ExternalApiException.class, () -> client.getDetail("A99915801")
        );

        for (ExternalApiException exception : new ExternalApiException[]{basic, detail}) {
            assertThat(exception).isNotNull();
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
            assertThat(exception.isRetryable()).isFalse();
            assertThat(exception.getMessage()).contains("resultCode=30");
        }
        server.verify();
    }

    @Test
    void responseWithoutResultCodeIsFailureNotMissingComplex() {
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess("""
                        {"response":{"body":{"item":{"kaptCode":null}}}}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThat(catchThrowableOfType(ExternalApiException.class, () -> client.getBasic("A1001")))
                .isNotNull()
                .satisfies(exception -> assertThat(exception.isRetryable()).isFalse());
        assertThat(catchThrowableOfType(ExternalApiException.class, () -> client.getDetail("A1001")))
                .isNotNull();
        server.verify();
    }

    @Test
    void timeoutIsRetryableAndHidesServiceKey() {
        server.expect(requestTo(containsString("serviceKey=" + SERVICE_KEY)))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.getBasic("A1001")
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getMessage()).doesNotContain("serviceKey").doesNotContain(SERVICE_KEY);
        assertThat(exception.getCause()).isNull();
        server.verify();
    }

    @Test
    void serverErrorIsRetryable() {
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.getDetail("A1001")
        );

        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getHttpStatus()).isEqualTo(502);
        server.verify();
    }

    private static String fixture(String name) {
        return AptBasisInfoClientFixtures.fixture(name);
    }
}
