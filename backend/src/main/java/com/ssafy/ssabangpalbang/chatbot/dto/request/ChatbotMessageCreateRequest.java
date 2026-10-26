package com.ssafy.ssabangpalbang.chatbot.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * {@code @Size}는 trim 이전 길이를 본다. 정본은 「앞뒤 공백 제거 후 1~1000자」이므로
 * Service가 trim 후 길이를 다시 검증한다.
 *
 * <p>{@code location}은 사용자가 「내 위치 기준」을 고른 질문에만 붙는 선택 입력이다(BE-002).
 * 이번 단계에서는 형식만 검증하고 저장·로그·LLM 전달에 쓰지 않는다.
 */
public record ChatbotMessageCreateRequest(
        @NotBlank(message = "질문 내용을 입력해 주세요.")
        @Size(max = 1000, message = "질문은 1000자 이하여야 합니다.")
        String content,

        @Valid
        Location location
) {

    public ChatbotMessageCreateRequest(String content) {
        this(content, null);
    }

    /**
     * 정확한 좌표가 로그·예외 메시지에 남지 않도록 {@code toString}을 가린다.
     */
    public record Location(
            @NotNull(message = "위도를 입력해 주세요.")
            @DecimalMin(value = "-90.0", message = "위도는 -90 이상이어야 합니다.")
            @DecimalMax(value = "90.0", message = "위도는 90 이하여야 합니다.")
            Double latitude,

            @NotNull(message = "경도를 입력해 주세요.")
            @DecimalMin(value = "-180.0", message = "경도는 -180 이상이어야 합니다.")
            @DecimalMax(value = "180.0", message = "경도는 180 이하여야 합니다.")
            Double longitude,

            @NotNull(message = "위치 오차 반경을 입력해 주세요.")
            @DecimalMin(value = "0.0", message = "위치 오차 반경은 0 이상이어야 합니다.")
            @DecimalMax(value = "1000.0", message = "위치 오차 반경은 1000m 이하여야 합니다.")
            Double accuracy,

            @NotNull(message = "위치 측정 시각을 입력해 주세요.")
            OffsetDateTime capturedAt
    ) {

        static final Duration MAX_AGE = Duration.ofMinutes(10);
        static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(1);

        /** FE는 2분 안의 위치만 보낸다. 서버는 시계 오차를 고려해 더 느슨하게 거른다. */
        @JsonIgnore
        @AssertTrue(message = "위치 측정 시각이 올바르지 않거나 만료되었습니다.")
        public boolean isCapturedAtWithinRange() {
            if (capturedAt == null) {
                return true; // @NotNull이 따로 잡는다.
            }
            OffsetDateTime now = OffsetDateTime.now();
            return !capturedAt.isAfter(now.plus(MAX_FUTURE_SKEW))
                    && !capturedAt.isBefore(now.minus(MAX_AGE));
        }

        @Override
        public String toString() {
            return "Location[redacted]";
        }
    }
}
