package com.ssafy.ssabangpalbang.chatbot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** 챗봇 답변에 붙이는 임장 공개 사진의 최대 장수다. */
@ConfigurationProperties(prefix = "ssabangpalbang.chatbot.photo")
public record ChatbotPhotoProperties(
        @DefaultValue("4") int maxCount
) {

    public ChatbotPhotoProperties {
        if (maxCount < 1 || maxCount > 10) {
            throw new IllegalArgumentException(
                    "chatbot photo max-count must be between 1 and 10"
            );
        }
    }
}
