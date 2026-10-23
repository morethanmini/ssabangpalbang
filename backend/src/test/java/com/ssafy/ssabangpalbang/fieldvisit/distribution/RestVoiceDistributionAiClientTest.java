package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** FastAPI는 모르는 필드를 거부(extra=forbid)하므로 요청 JSON 모양을 그대로 고정한다. */
class RestVoiceDistributionAiClientTest {

    private MockRestServiceServer server;
    private RestVoiceDistributionAiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai:8000");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestVoiceDistributionAiClient(builder.build(), "/internal/v1/stt/distribution");
    }

    @Test
    void 계약대로_보내고_응답을_읽는다() {
        server.expect(requestTo("http://ai:8000/internal/v1/stt/distribution"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"segments":[{"seq":0,"startMs":null,"endMs":null,"text":"놀이터"}],
                         "items":[{"checklistItemId":501,"text":"놀이터 바닥"}]}
                        """, JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"spans":[{"seq":0,"charStart":0,"charEnd":3,"text":"놀이터","startMs":null,"endMs":null,
                          "timeEstimated":false,"status":"SUGGESTED",
                          "candidates":[{"checklistItemId":501,"score":0.71}]}],
                         "model":"e5","minScore":0.6}
                        """, MediaType.APPLICATION_JSON));

        VoiceDistributionAiResponse response = client.distribute(new VoiceDistributionAiRequest(
                List.of(new VoiceDistributionAiRequest.Segment(0, null, null, "놀이터")),
                List.of(new VoiceDistributionAiRequest.Item(501L, "놀이터 바닥"))
        ));

        assertThat(response.spans()).hasSize(1);
        assertThat(response.spans().get(0).candidates().get(0).checklistItemId()).isEqualTo(501L);
        server.verify();
    }

    @Test
    void 요청_거부는_rejected로_서버_오류는_일시_장애로_구분한다() {
        server.expect(requestTo("http://ai:8000/internal/v1/stt/distribution"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));
        assertThatThrownBy(() -> client.distribute(new VoiceDistributionAiRequest(List.of(), List.of())))
                .isInstanceOfSatisfying(VoiceDistributionUnavailableException.class,
                        exception -> assertThat(exception.isRejected()).isTrue());

        server.reset();
        server.expect(requestTo("http://ai:8000/internal/v1/stt/distribution"))
                .andRespond(withServerError());
        assertThatThrownBy(() -> client.distribute(new VoiceDistributionAiRequest(List.of(), List.of())))
                .isInstanceOfSatisfying(VoiceDistributionUnavailableException.class,
                        exception -> assertThat(exception.isRejected()).isFalse());
    }
}
