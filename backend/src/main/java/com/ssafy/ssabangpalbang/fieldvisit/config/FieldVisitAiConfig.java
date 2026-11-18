package com.ssafy.ssabangpalbang.fieldvisit.config;

import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistSelectAiClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.RestChecklistAiClient;
import com.ssafy.ssabangpalbang.fieldvisit.client.RestChecklistSelectAiClient;
import com.ssafy.ssabangpalbang.fieldvisit.distribution.RestVoiceDistributionAiClient;
import com.ssafy.ssabangpalbang.fieldvisit.distribution.VoiceDistributionAiClient;
import com.ssafy.ssabangpalbang.report.config.AiInternalAuthHeader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(FieldVisitAiProperties.class)
public class FieldVisitAiConfig {

    @Bean
    @ConditionalOnMissingBean(ChecklistAiClient.class)
    ChecklistAiClient checklistAiClient(
            FieldVisitAiProperties properties,
            RestClient.Builder restClientBuilder,
            @Value(AiInternalAuthHeader.TOKEN_PROPERTY) String internalToken
    ) {
        return new RestChecklistAiClient(
                buildRestClient(properties, restClientBuilder, internalToken),
                properties
        );
    }

    @Bean
    @ConditionalOnMissingBean(ChecklistSelectAiClient.class)
    ChecklistSelectAiClient checklistSelectAiClient(
            FieldVisitAiProperties properties,
            RestClient.Builder restClientBuilder,
            @Value(AiInternalAuthHeader.TOKEN_PROPERTY) String internalToken
    ) {
        return new RestChecklistSelectAiClient(
                buildRestClient(properties, restClientBuilder, internalToken),
                properties
        );
    }

    @Bean
    @ConditionalOnMissingBean(VoiceDistributionAiClient.class)
    VoiceDistributionAiClient voiceDistributionAiClient(
            FieldVisitAiProperties properties,
            RestClient.Builder restClientBuilder,
            @Value(AiInternalAuthHeader.TOKEN_PROPERTY) String internalToken
    ) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.distributionReadTimeout());
        return new RestVoiceDistributionAiClient(
                AiInternalAuthHeader.apply(restClientBuilder.clone(), internalToken)
                        .requestFactory(requestFactory)
                        .baseUrl(properties.baseUrl())
                        .build(),
                properties.distributionPath()
        );
    }

    private static RestClient buildRestClient(
            FieldVisitAiProperties properties,
            RestClient.Builder restClientBuilder,
            String internalToken
    ) {
        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());

        return AiInternalAuthHeader.apply(restClientBuilder, internalToken)
                .requestFactory(requestFactory)
                .baseUrl(properties.baseUrl())
                .build();
    }
}
