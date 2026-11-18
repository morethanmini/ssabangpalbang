package com.ssafy.ssabangpalbang.residenceevidence.config;

import com.ssafy.ssabangpalbang.media.config.MediaGatewayProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 거주 증빙 전용 게이트웨이 클라이언트(INF-007/221).
 *
 * <p>회원·스터디 미디어와 AI 컨테이너가 쓰는 {@code MEDIA_GATEWAY_INTERNAL_TOKEN}과 다른 전용 토큰을 쓴다.
 * 게이트웨이는 토큰별로 purpose를 허용하므로, 같은 토큰을 쓰면 AI 프로세스도 증빙 URL을 받을 수 있다.
 * 그래서 두 값이 같으면 기동을 멈춘다. 기능이 꺼져 있으면 이 클라이언트는 만들지 않는다.
 */
@Configuration
@EnableConfigurationProperties(ResidenceEvidenceProperties.class)
public class ResidenceEvidenceConfiguration {

    public static final String REST_CLIENT = "residenceEvidenceGatewayRestClient";

    @Bean(REST_CLIENT)
    @Qualifier(REST_CLIENT)
    @ConditionalOnProperty(
            prefix = "ssabangpalbang.residence-evidence",
            name = "enabled",
            havingValue = "true"
    )
    public RestClient residenceEvidenceGatewayRestClient(
            RestClient.Builder builder,
            ResidenceEvidenceProperties properties,
            ObjectProvider<MediaGatewayProperties> mediaGatewayProperties
    ) {
        requireDedicatedToken(properties, mediaGatewayProperties.getIfAvailable());

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.gateway().connectTimeout());
        requestFactory.setReadTimeout(properties.gateway().readTimeout());

        return builder
                .baseUrl(properties.gateway().baseUrl())
                .requestFactory(requestFactory)
                .defaultHeader("Authorization", "Bearer " + properties.gateway().token())
                .build();
    }

    static void requireDedicatedToken(
            ResidenceEvidenceProperties properties,
            MediaGatewayProperties mediaGatewayProperties
    ) {
        if (mediaGatewayProperties == null) {
            return;
        }
        String mediaToken = mediaGatewayProperties.internalToken();
        if (mediaToken != null
                && !mediaToken.isBlank()
                && mediaToken.strip().equals(properties.gateway().token().strip())) {
            throw new IllegalStateException(
                    "ssabangpalbang.residence-evidence.gateway.token must differ from "
                            + "ssabangpalbang.media.gateway.internal-token"
            );
        }
    }
}
