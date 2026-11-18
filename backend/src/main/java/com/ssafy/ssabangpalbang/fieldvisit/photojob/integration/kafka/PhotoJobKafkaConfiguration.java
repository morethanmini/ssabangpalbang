package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * 사진 작업 결과 리스너 전용 컨테이너 팩토리다.
 *
 * <p>오류 처리기를 Bean으로 등록하지 않는다. Spring Boot는 CommonErrorHandler Bean이
 * 하나일 때만 기본 팩토리에 적용하므로, 두 번째 Bean을 만들면 STT 리스너의
 * DLT 설정이 사라진다.</p>
 */
@Configuration
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.photo-job",
        name = "enabled",
        havingValue = "true"
)
public class PhotoJobKafkaConfiguration {

    public static final String LISTENER_CONTAINER_FACTORY =
            "photoJobKafkaListenerContainerFactory";

    @Bean
    NewTopic photoJobRequestTopic(PhotoJobProperties properties) {
        return TopicBuilder.name(properties.requestTopic()).partitions(1).replicas(1).build();
    }

    @Bean
    NewTopic photoJobResultTopic(PhotoJobProperties properties) {
        return TopicBuilder.name(properties.resultTopic()).partitions(1).replicas(1).build();
    }

    @Bean
    NewTopic photoJobResultDltTopic(PhotoJobProperties properties) {
        return TopicBuilder.name(properties.resultDltTopic()).partitions(1).replicas(1).build();
    }

    @Bean(name = LISTENER_CONTAINER_FACTORY)
    ConcurrentKafkaListenerContainerFactory<Object, Object> photoJobKafkaListenerContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory,
            KafkaTemplate<String, String> kafkaTemplate,
            PhotoJobProperties properties
    ) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        factory.setCommonErrorHandler(resultErrorHandler(kafkaTemplate, properties));
        return factory;
    }

    static DefaultErrorHandler resultErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            PhotoJobProperties properties
    ) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(
                        properties.resultDltTopic(),
                        -1
                )
        );
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setWaitForSendResultTimeout(properties.publishTimeout());
        recoverer.setLogRecoveryRecord(false);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                recoverer,
                new FixedBackOff(
                        properties.resultRetryBackoff().toMillis(),
                        properties.resultMaxRetries()
                )
        );
        errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }
}
