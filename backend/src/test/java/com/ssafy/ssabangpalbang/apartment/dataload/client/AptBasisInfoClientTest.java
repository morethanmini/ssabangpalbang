package com.ssafy.ssabangpalbang.apartment.dataload.client;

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
    void parsesBasicInfo() {
        server.expect(requestTo(containsString("getAphusBassInfoV4")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"00"},"body":{"item":{
                          "doroJuso":"서울특별시 강남구 역삼로 314","kaptAddr":"서울특별시 강남구 역삼동 1",
                          "kaptdaCnt":"1297","kaptUsedate":"20050301"}}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getBasic("A1001")).hasValueSatisfying(basic -> {
            assertThat(basic.doroJuso()).isEqualTo("서울특별시 강남구 역삼로 314");
            assertThat(basic.kaptdaCnt()).isEqualTo("1297");
        });
        server.verify();
    }

    @Test
    void returnsEmptyWhenItemIsMissing() {
        server.expect(requestTo(containsString("getAphusBassInfoV4")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"00"},"body":{"item":""}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getBasic("A1001")).isEmpty();
        server.verify();
    }

    @Test
    void throwsOnEmptyBody() {
        server.expect(requestTo(containsString("getAphusBassInfoV4")))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.getBasic("A1001")
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        server.verify();
    }

    @Test
    void returnsEmptyOnNoDataResultCode() {
        server.expect(requestTo(containsString("getAphusDtlInfoV4")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"03"}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getDetail("A1001")).isEmpty();
        server.verify();
    }

    @Test
    void throwsOnErrorResultCode() {
        server.expect(requestTo(containsString("getAphusBassInfoV4")))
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
        server.expect(requestTo(containsString("getAphusDtlInfoV4")))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.getDetail("A1001")
        );

        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getHttpStatus()).isEqualTo(502);
        server.verify();
    }
}
