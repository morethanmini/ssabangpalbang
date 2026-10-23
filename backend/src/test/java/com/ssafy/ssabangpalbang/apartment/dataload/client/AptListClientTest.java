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

class AptListClientTest {

    private static final String SERVICE_KEY = "test-key";

    private MockRestServiceServer server;
    private AptListClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new AptListClient(restTemplate, SERVICE_KEY, 0);
    }

    @Test
    void parsesApartmentList() {
        server.expect(requestTo(containsString("sigunguCode=11680")))
                .andRespond(withSuccess(response(1, """
                        {"kaptCode":"A1001","kaptName":"테스트아파트","bjdCode":"1168010100",
                         "as2":"강남구","as3":"역삼동"}
                        """), MediaType.APPLICATION_JSON));

        var result = client.findBySigunguCode("11680");

        assertThat(result).singleElement().satisfies(item -> {
            assertThat(item.kaptCode()).isEqualTo("A1001");
            assertThat(item.kaptName()).isEqualTo("테스트아파트");
            assertThat(item.bjdCode()).isEqualTo("1168010100");
            assertThat(item.as2()).isEqualTo("강남구");
            assertThat(item.as3()).isEqualTo("역삼동");
        });
        server.verify();
    }

    @Test
    void requestsNextPageWhenTotalCountExceedsPageItems() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess(response(2,
                        "{\"kaptCode\":\"A1\",\"kaptName\":\"첫째\"}"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("pageNo=2")))
                .andRespond(withSuccess(response(2,
                        "{\"kaptCode\":\"A2\",\"kaptName\":\"둘째\"}"), MediaType.APPLICATION_JSON));

        assertThat(client.findBySigunguCode("11680")).hasSize(2);
        server.verify();
    }

    @Test
    void returnsEmptyListWhenTotalCountIsZero() {
        server.expect(requestTo(containsString("sigunguCode=11680")))
                .andRespond(withSuccess(response(0, ""), MediaType.APPLICATION_JSON));

        assertThat(client.findBySigunguCode("11680")).isEmpty();
        server.verify();
    }

    @Test
    void returnsEmptyListOnNoDataResultCode() {
        server.expect(requestTo(containsString("sigunguCode=11680")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"03","resultMsg":"NODATA_ERROR"}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.findBySigunguCode("11680")).isEmpty();
        server.verify();
    }

    @Test
    void throwsNonRetryableListFetchFailureOnServiceKeyError() {
        server.expect(requestTo(containsString("serviceKey=test-key")))
                .andRespond(withSuccess("""
                        {"response":{"header":{"resultCode":"30","resultMsg":"SERVICE_KEY_ERROR"}}}
                        """, MediaType.APPLICATION_JSON));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.findBySigunguCode("11680")
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.LIST_FETCH_FAILED);
        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getMessage()).contains("resultCode=30");
        server.verify();
    }

    @Test
    void timeoutBecomesRetryableFailureWithoutServiceKeyInMessage() {
        server.expect(requestTo(containsString("serviceKey=test-key")))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.findBySigunguCode("11680")
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.LIST_FETCH_FAILED);
        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getHttpStatus()).isNull();
        assertThat(exception.getMessage())
                .contains("ResourceAccessException", "SocketTimeoutException")
                .doesNotContain("serviceKey")
                .doesNotContain(SERVICE_KEY)
                .doesNotContain("apis.data.go.kr");
        assertThat(exception.getCause()).isNull();
        server.verify();
    }

    @Test
    void serverErrorIsRetryableAndKeepsHttpStatus() {
        server.expect(requestTo(containsString("sigunguCode=11680")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.findBySigunguCode("11680")
        );

        assertThat(exception.isRetryable()).isTrue();
        assertThat(exception.getHttpStatus()).isEqualTo(503);
        assertThat(exception.getMessage()).contains("status=503").doesNotContain(SERVICE_KEY);
        server.verify();
    }

    @Test
    void clientErrorIsNotRetryable() {
        server.expect(requestTo(containsString("sigunguCode=11680")))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.findBySigunguCode("11680")
        );

        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getHttpStatus()).isEqualTo(403);
        server.verify();
    }

    @Test
    void stopsWhenPageReturnsNoItems() {
        server.expect(requestTo(containsString("pageNo=1")))
                .andRespond(withSuccess(response(5,
                        "{\"kaptCode\":\"A1\"}"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("pageNo=2")))
                .andRespond(withSuccess(response(5, ""), MediaType.APPLICATION_JSON));

        assertThat(client.findBySigunguCode("11680")).hasSize(1);
        server.verify();
    }

    private String response(int totalCount, String items) {
        return """
                {"response":{"header":{"resultCode":"00"},"body":{
                  "totalCount":%d,"items":[%s]
                }}}
                """.formatted(totalCount, items);
    }
}
