package com.ssafy.ssabangpalbang.apartment.dataload.client;

import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KakaoGeocodingClientTest {

    private MockRestServiceServer server;
    private KakaoGeocodingClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new KakaoGeocodingClient(restTemplate, "kakao-test-key", 0);
    }

    @Test
    void returnsCoordinateAndSendsAuthorizationHeader() {
        server.expect(requestTo(containsString("query=")))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "KakaoAK kakao-test-key"))
                .andRespond(withSuccess("""
                        {"documents":[{"x":"127.0654","y":"37.4812"}]}
                        """, MediaType.APPLICATION_JSON));

        var coordinate = client.find("서울 강남구");

        assertThat(coordinate).isPresent().get().satisfies(value -> {
            assertThat(value.longitude()).isEqualTo(127.0654);
            assertThat(value.latitude()).isEqualTo(37.4812);
        });
        server.verify();
    }

    @Test
    void returnsEmptyWhenDocumentsAreEmpty() {
        server.expect(requestTo(containsString("query=")))
                .andRespond(withSuccess("{\"documents\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.find("없는 주소")).isEmpty();
        server.verify();
    }

    @Test
    void unauthorizedIsNonRetryableFailure() {
        server.expect(requestTo(containsString("query=")))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.find("서울 강남구")
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        assertThat(exception.isRetryable()).isFalse();
        assertThat(exception.getHttpStatus()).isEqualTo(401);
        assertThat(exception.getMessage()).doesNotContain("kakao-test-key");
        server.verify();
    }

    @Test
    void findCandidatesReturnsAddressesLegalDongCodeAndSendsSize() {
        server.expect(requestTo(containsString("size=5")))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "KakaoAK kakao-test-key"))
                .andRespond(withSuccess("""
                        {"documents":[
                          {"x":"127.0654","y":"37.4812",
                           "address":{"address_name":"서울 강남구 개포동 12","b_code":"1168010300"},
                           "road_address":{"address_name":"서울 강남구 개포로 311"}},
                          {"x":"bad","y":"37.0","address":{"b_code":"1168010100"},"road_address":null},
                          {"x":"127.1","y":"37.5","address":null,"road_address":{"address_name":"서울 강남구 도로 1"}}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        var candidates = client.findCandidates("서울 강남구 개포로 311", 5);

        assertThat(candidates).hasSize(2);
        assertThat(candidates.get(0)).satisfies(candidate -> {
            assertThat(candidate.roadAddress()).isEqualTo("서울 강남구 개포로 311");
            assertThat(candidate.jibunAddress()).isEqualTo("서울 강남구 개포동 12");
            assertThat(candidate.legalDongCode()).isEqualTo("1168010300");
            assertThat(candidate.longitude()).isEqualTo(127.0654);
            assertThat(candidate.latitude()).isEqualTo(37.4812);
        });
        assertThat(candidates.get(1).legalDongCode()).as("지번 주소 없음").isNull();
        assertThat(candidates.get(1).jibunAddress()).isNull();
        server.verify();
    }

    @Test
    void findCandidatesReadsBuildingNameAndBlankOrMissingIsNull() {
        server.expect(requestTo(containsString("size=10")))
                .andRespond(withSuccess("""
                        {"documents":[
                          {"x":"127.0761","y":"37.6487",
                           "address":{"address_name":"서울 노원구 중계동 502-1","b_code":"1135010600"},
                           "road_address":{"address_name":"서울 노원구 동일로207길 17","building_name":"중계그린아파트 A,B 상가"}},
                          {"x":"127.1","y":"37.5",
                           "address":{"address_name":"서울 노원구 중계동 1","b_code":"1135010600"},
                           "road_address":{"address_name":"서울 노원구 도로 1","building_name":"  "}},
                          {"x":"127.2","y":"37.6",
                           "address":{"address_name":"서울 노원구 중계동 2","b_code":"1135010600"},
                           "road_address":null}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        var candidates = client.findCandidates("서울특별시 노원구 중계동 502-1", 10);

        assertThat(candidates).hasSize(3);
        assertThat(candidates.get(0).buildingName()).isEqualTo("중계그린아파트 A,B 상가");
        assertThat(candidates.get(1).buildingName()).as("빈 건물명").isNull();
        assertThat(candidates.get(2).buildingName()).as("road_address null").isNull();
        assertThat(candidates.get(2).roadAddress()).isNull();
        server.verify();
    }

    @Test
    void fiveArgumentCandidateHasNoBuildingName() {
        assertThat(new com.ssafy.ssabangpalbang.apartment.dataload.dto.GeocodingCandidate(
                "도로", "지번", "1135010600", 127.0, 37.0
        ).buildingName()).isNull();
    }

    @Test
    void findCandidatesWithBlankAddressDoesNotCall() {
        assertThat(client.findCandidates(" ", 5)).isEmpty();
        assertThat(client.getCallCount()).isZero();
    }

    @Test
    void findCandidatesFailureIsExternalApiExceptionWithoutKey() {
        server.expect(requestTo(containsString("query=")))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.findCandidates("서울 강남구", 5)
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        assertThat(exception.getMessage()).doesNotContain("kakao-test-key");
        server.verify();
    }

    @Test
    void timeoutIsRetryableFailure() {
        server.expect(requestTo(containsString("query=")))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        ExternalApiException exception = catchThrowableOfType(
                ExternalApiException.class, () -> client.find("서울 강남구")
        );

        assertThat(exception.isRetryable()).isTrue();
        server.verify();
    }
}
