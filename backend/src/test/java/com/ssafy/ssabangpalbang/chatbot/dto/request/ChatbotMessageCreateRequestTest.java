package com.ssafy.ssabangpalbang.chatbot.dto.request;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class ChatbotMessageCreateRequestTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private ChatbotMessageCreateRequest read(String json) throws Exception {
        return objectMapper.readValue(json, ChatbotMessageCreateRequest.class);
    }

    private static String body(String latitude, String longitude,
                               String accuracy, OffsetDateTime capturedAt) {
        return "{\"content\":\"q\",\"location\":{\"latitude\":" + latitude
                + ",\"longitude\":" + longitude + ",\"accuracy\":" + accuracy
                + ",\"capturedAt\":\"" + capturedAt + "\"}}";
    }

    @Test
    void 유효한_위치는_그대로_돌려준다() throws Exception {
        ChatbotMessageCreateRequest request = read(
                body("37.50123", "127.03912", "35", OffsetDateTime.now().minusSeconds(40)));

        assertThat(request.validLocation()).isNotNull();
        assertThat(request.validLocation().latitude()).isEqualTo(37.50123);
        assertThat(request.validLocation().accuracy()).isEqualTo(35.0);
    }

    @Test
    void UTC_Z_표기_시각도_읽는다() throws Exception {
        String utc = OffsetDateTime.now().minusSeconds(10)
                .withOffsetSameInstant(java.time.ZoneOffset.UTC).toString();
        ChatbotMessageCreateRequest request = read(
                "{\"content\":\"q\",\"location\":{\"latitude\":37.5,\"longitude\":127.1,"
                        + "\"accuracy\":20,\"capturedAt\":\"" + utc + "\"}}");

        assertThat(request.validLocation()).isNotNull();
    }

    @Test
    void 범위_밖_좌표_오차_시각은_null이다() throws Exception {
        OffsetDateTime now = OffsetDateTime.now();
        assertThat(read(body("91", "127", "10", now)).validLocation()).isNull();
        assertThat(read(body("-91", "127", "10", now)).validLocation()).isNull();
        assertThat(read(body("37", "181", "10", now)).validLocation()).isNull();
        assertThat(read(body("37", "127", "-1", now)).validLocation()).isNull();
        assertThat(read(body("37", "127", "1001", now)).validLocation()).isNull();
        assertThat(read(body("37", "127", "10", now.plusMinutes(2))).validLocation()).isNull();
        assertThat(read(body("37", "127", "10", now.minusMinutes(11))).validLocation()).isNull();
    }

    @Test
    void 읽을_수_없는_위치는_null이고_질문은_유지된다() throws Exception {
        ChatbotMessageCreateRequest broken = read(
                "{\"content\":\"질문\",\"location\":{\"latitude\":\"abc\"}}");
        ChatbotMessageCreateRequest text = read("{\"content\":\"질문\",\"location\":\"서울\"}");
        ChatbotMessageCreateRequest badTime = read(
                "{\"content\":\"질문\",\"location\":{\"latitude\":37,\"longitude\":127,"
                        + "\"accuracy\":1,\"capturedAt\":\"어제\"}}");

        assertThat(broken.content()).isEqualTo("질문");
        assertThat(broken.validLocation()).isNull();
        assertThat(text.validLocation()).isNull();
        assertThat(badTime.validLocation()).isNull();
    }

    @Test
    void 위치_toString은_좌표를_노출하지_않는다() throws Exception {
        ChatbotMessageCreateRequest request = read(
                body("37.50123", "127.03912", "35", OffsetDateTime.now()));

        assertThat(request.toString()).doesNotContain("37.50123").doesNotContain("127.03912");
    }
}
