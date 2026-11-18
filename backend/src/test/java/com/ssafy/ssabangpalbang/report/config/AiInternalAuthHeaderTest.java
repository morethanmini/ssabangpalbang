package com.ssafy.ssabangpalbang.report.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AiInternalAuthHeaderTest {

    @Test
    void 토큰이_있으면_Bearer_헤더를_붙인다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(header(HttpHeaders.AUTHORIZATION, "Bearer secret"))
                .andRespond(withSuccess());

        AiInternalAuthHeader.apply(builder, " secret ").build()
                .post().uri("http://ai:8000/internal/v1/chatbot/answers")
                .retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void 토큰이_비어_있으면_헤더를_붙이지_않는다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess());

        AiInternalAuthHeader.apply(builder, "").build()
                .post().uri("http://ai:8000/internal/v1/chatbot/answers")
                .retrieve().toBodilessEntity();

        server.verify();
    }
}
