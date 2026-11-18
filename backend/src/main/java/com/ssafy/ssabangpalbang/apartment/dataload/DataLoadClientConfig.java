package com.ssafy.ssabangpalbang.apartment.dataload;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

/**
 * 공공데이터·카카오 적재 클라이언트 전용 HTTP 빈. ApartmentSyncJob·TransactionSyncJob이 쓴다.
 * 타임아웃이 없으면 응답 지연 시 Partition이 무기한 멈추므로 connect/read 타임아웃을 항상 건다.
 */
@Configuration
@EnableConfigurationProperties(DataLoadProperties.class)
public class DataLoadClientConfig {

    @Bean
    @Qualifier("publicDataRestTemplate")
    public RestTemplate publicDataRestTemplate(DataLoadProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeout());
        requestFactory.setReadTimeout(properties.getReadTimeout());
        return new RestTemplate(requestFactory);
    }
}
