package com.ssafy.ssabangpalbang.chatbot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** 챗봇 주변 장소 검색의 기본 반경·상한 설정이다(정책 P3: 기본 2km, 최대 10개). */
@ConfigurationProperties(prefix = "ssabangpalbang.chatbot.place")
public record ChatbotPlaceProperties(
        @DefaultValue("2000") int defaultRadiusMeters,
        @DefaultValue("2000") int maxRadiusMeters,
        @DefaultValue("10") int maxResults
) {

    public ChatbotPlaceProperties {
        if (maxRadiusMeters < 1 || maxRadiusMeters > 20_000) {
            throw new IllegalArgumentException(
                    "chatbot place max-radius-meters must be between 1 and 20000"
            );
        }
        if (defaultRadiusMeters < 1 || defaultRadiusMeters > maxRadiusMeters) {
            throw new IllegalArgumentException(
                    "chatbot place default-radius-meters must be between 1 and max-radius-meters"
            );
        }
        if (maxResults < 1 || maxResults > 15) {
            throw new IllegalArgumentException(
                    "chatbot place max-results must be between 1 and 15"
            );
        }
    }
}
