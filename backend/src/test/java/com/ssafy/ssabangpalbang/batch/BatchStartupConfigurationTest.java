package com.ssafy.ssabangpalbang.batch;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.batch.JobLauncherApplicationRunner;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-157: Spring Batch 의존성 추가 후에도 기동 시 Job을 실행하지 않고,
 * 운영·로컬은 BATCH_* 스키마를 Flyway(V39)에만 맡기는지 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class BatchStartupConfigurationTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void 기동_시_Job_실행기를_등록하지_않는다() {
        assertThat(applicationContext.getBeanNamesForType(JobLauncherApplicationRunner.class))
                .isEmpty();
        assertThat(applicationContext.getBeanNamesForType(JobRepository.class))
                .isNotEmpty();
    }

    @Test
    void 테스트_H2에는_Batch_메타_테이블이_만들어진다() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM batch_job_instance",
                Integer.class
        );

        assertThat(count).isNotNull();
    }

    @Test
    void 기본_설정은_Job_자동실행과_스키마_자동생성을_끈다() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load(
                "application",
                new FileSystemResource("src/main/resources/application.yaml")
        );

        assertThat(property(sources, "spring.batch.job.enabled")).isEqualTo("false");
        assertThat(property(sources, "spring.batch.jdbc.initialize-schema")).isEqualTo("never");
    }

    @Test
    void 로컬_운영_프로필은_Batch_스키마_자동생성을_켜지_않는다() throws IOException {
        for (String file : List.of("application-local.yaml", "application-prod.yaml")) {
            List<PropertySource<?>> sources = new YamlPropertySourceLoader().load(
                    file,
                    new FileSystemResource("src/main/resources/" + file)
            );

            assertThat(property(sources, "spring.batch.jdbc.initialize-schema"))
                    .as(file)
                    .isNull();
            assertThat(property(sources, "spring.batch.job.enabled"))
                    .as(file)
                    .isNull();
        }
    }

    private String property(List<PropertySource<?>> sources, String name) {
        return sources.stream()
                .map(source -> source.getProperty(name))
                .filter(value -> value != null)
                .map(String::valueOf)
                .findFirst()
                .orElse(null);
    }
}
