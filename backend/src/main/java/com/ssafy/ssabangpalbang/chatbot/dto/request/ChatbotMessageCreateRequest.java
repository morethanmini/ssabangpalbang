package com.ssafy.ssabangpalbang.chatbot.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.io.IOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/**
 * {@code @Size}는 trim 이전 길이를 본다. 정본은 「앞뒤 공백 제거 후 1~1000자」이므로
 * Service가 trim 후 길이를 다시 검증한다.
 *
 * <p>{@code location}은 사용자가 「내 위치 기준」을 고른 질문에만 붙는 선택 입력이다(BE-002).
 * 위치가 잘못됐다고 질문을 막지 않는다: 읽을 수 없거나 범위·시각이 맞지 않는 위치는 없는 것으로 보고
 * 단지 중심 기준으로 답한다(FE-001 합의 제안). 이번 단계에서는 저장·로그·LLM 전달에 쓰지 않는다.
 */
public record ChatbotMessageCreateRequest(
        @NotBlank(message = "질문 내용을 입력해 주세요.")
        @Size(max = 1000, message = "질문은 1000자 이하여야 합니다.")
        String content,

        @JsonDeserialize(using = LenientLocationDeserializer.class)
        Location location
) {

    public ChatbotMessageCreateRequest(String content) {
        this(content, null);
    }

    /** 범위·시각이 모두 맞는 위치만 돌려주고, 그 밖에는 null(단지 중심 기준)이다. */
    @JsonIgnore
    public Location validLocation() {
        return location != null && location.isUsable(OffsetDateTime.now())
                ? location
                : null;
    }

    /**
     * 정확한 좌표가 로그·예외 메시지에 남지 않도록 {@code toString}을 가린다.
     */
    public record Location(
            double latitude,
            double longitude,
            double accuracy,
            OffsetDateTime capturedAt
    ) {

        static final double MAX_ACCURACY_METERS = 1000.0;
        static final Duration MAX_AGE = Duration.ofMinutes(10);
        static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(1);

        /** FE는 100m·2분 안의 위치만 보낸다. 서버는 시계 오차를 고려해 더 느슨하게 거른다. */
        boolean isUsable(OffsetDateTime now) {
            return Double.isFinite(latitude) && latitude >= -90 && latitude <= 90
                    && Double.isFinite(longitude) && longitude >= -180 && longitude <= 180
                    && Double.isFinite(accuracy) && accuracy >= 0 && accuracy <= MAX_ACCURACY_METERS
                    && capturedAt != null
                    && !capturedAt.isAfter(now.plus(MAX_FUTURE_SKEW))
                    && !capturedAt.isBefore(now.minus(MAX_AGE));
        }

        @Override
        public String toString() {
            return "Location[redacted]";
        }
    }

    /** 위치 객체를 읽지 못하면(필드 누락·타입·시각 형식 오류) 질문 전체를 거절하지 않고 null로 둔다. */
    static class LenientLocationDeserializer extends JsonDeserializer<Location> {

        @Override
        public Location deserialize(JsonParser parser, DeserializationContext context)
                throws IOException {
            JsonNode node = parser.readValueAsTree();
            if (node == null || !node.isObject()
                    || !isNumber(node, "latitude")
                    || !isNumber(node, "longitude")
                    || !isNumber(node, "accuracy")
                    || !node.path("capturedAt").isTextual()) {
                return null;
            }
            try {
                return new Location(
                        node.get("latitude").asDouble(),
                        node.get("longitude").asDouble(),
                        node.get("accuracy").asDouble(),
                        OffsetDateTime.parse(node.get("capturedAt").asText())
                );
            } catch (DateTimeParseException exception) {
                return null;
            }
        }

        private static boolean isNumber(JsonNode node, String field) {
            return node.path(field).isNumber();
        }
    }
}
