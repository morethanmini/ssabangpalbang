package com.ssafy.ssabangpalbang.fieldvisit.client;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.ssafy.ssabangpalbang.fieldvisit.config.FieldVisitRouteProperties;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KakaoLocalPoiSearchTest {

    private static final String ONE_DOCUMENT = """
            {"documents":[
              {"id":"p1","place_name":"행복마트","category_name":"가정,생활 > 대형마트","road_address_name":"서울 어딘가","x":"127.001","y":"37.002","distance":"250","place_url":"http://place.map.kakao.com/p1"}
            ]}
            """;

    @Test
    void 검색은_placeUrl과_원본값을_보존하고_기준좌표와_반경을_요청한다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KakaoLocalPoiClient client = client(builder);
        server.expect(requestTo(containsString("category_group_code=MT1")))
                .andExpect(requestTo(containsString("radius=2000")))
                .andExpect(requestTo(containsString("x=127.0")))
                .andRespond(withSuccess(ONE_DOCUMENT, MediaType.APPLICATION_JSON));

        List<KakaoLocalPoi> result = client.search(FacilityType.MART, 37.0, 127.0, 2000, 10);

        assertThat(result).singleElement().satisfies(poi -> {
            assertThat(poi.id()).isEqualTo("p1");
            assertThat(poi.placeUrl()).isEqualTo("http://place.map.kakao.com/p1");
            assertThat(poi.distanceMeters()).isEqualTo(250);
        });
        server.verify();
    }

    @Test
    void 결과가_없으면_빈_목록이다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("category_group_code=MT1")))
                .andRespond(withSuccess("{\"documents\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client(builder).search(FacilityType.MART, 37.0, 127.0, 2000, 10)).isEmpty();
    }

    @Test
    void 같은_좌표_재검색은_캐시를_쓰고_다른_좌표는_다시_요청한다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KakaoLocalPoiClient client = client(builder);
        server.expect(requestTo(containsString("y=37.0&")))
                .andRespond(withSuccess(ONE_DOCUMENT, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("y=37.5&")))
                .andRespond(withSuccess("{\"documents\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.search(FacilityType.MART, 37.0, 127.0, 2000, 10)).hasSize(1);
        assertThat(client.search(FacilityType.MART, 37.0, 127.0, 2000, 10)).hasSize(1);
        assertThat(client.search(FacilityType.MART, 37.5, 127.0, 2000, 10)).isEmpty();
        server.verify();
    }

    @Test
    void HTTP_429는_쿼터_초과로_구분한다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("category_group_code=MT1")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> client(builder).search(FacilityType.MART, 37.0, 127.0, 2000, 10))
                .isInstanceOfSatisfying(KakaoLocalPoiUnavailableException.class,
                        e -> assertThat(e.reason())
                                .isEqualTo(KakaoLocalPoiUnavailableException.Reason.QUOTA_EXCEEDED));
    }

    @Test
    void 서버_오류는_장애로_구분한다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(containsString("category_group_code=MT1")))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> client(builder).search(FacilityType.MART, 37.0, 127.0, 2000, 10))
                .isInstanceOfSatisfying(KakaoLocalPoiUnavailableException.class,
                        e -> assertThat(e.reason())
                                .isEqualTo(KakaoLocalPoiUnavailableException.Reason.UNAVAILABLE));
    }

    @Test
    void 키가_없으면_장애다() {
        KakaoLocalPoiClient client = new KakaoLocalPoiClient(
                RestClient.create(), properties(""), Caffeine.newBuilder().build()
        );

        assertThatThrownBy(() -> client.search(FacilityType.MART, 37.0, 127.0, 2000, 10))
                .isInstanceOf(KakaoLocalPoiUnavailableException.class);
    }

    private static KakaoLocalPoiClient client(RestClient.Builder builder) {
        return new KakaoLocalPoiClient(
                builder.build(), properties("test-key"), Caffeine.newBuilder().build()
        );
    }

    private static FieldVisitRouteProperties properties(String apiKey) {
        FieldVisitRouteProperties properties = new FieldVisitRouteProperties();
        properties.getPoi().setRestApiKey(apiKey);
        properties.getPoi().setPageSize(15);
        return properties;
    }
}
