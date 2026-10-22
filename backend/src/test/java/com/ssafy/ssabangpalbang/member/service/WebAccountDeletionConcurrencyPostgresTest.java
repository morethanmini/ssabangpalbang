package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 웹 삭제 페이지를 두 번 연달아 제출해도 원장 unique 위반(500)이 아니라
 * 한 건 접수 + 한 건 "이미 탈퇴" 안내로 끝나는지 실제 DB 잠금으로 확인한다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class WebAccountDeletionConcurrencyPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test",
                false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId)
                        .asCompatibleSubstituteFor("postgres")
        )
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add(
                "spring.datasource.driver-class-name",
                () -> "org.postgresql.Driver"
        );
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add(
                "spring.kafka.bootstrap-servers",
                () -> "127.0.0.1:9092"
        );
    }

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired WebAccountDeletionService webAccountDeletionService;

    @MockitoBean RefreshTokenStore refreshTokenStore;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM member_withdrawal");
        jdbcTemplate.update("DELETE FROM member");
        jdbcTemplate.update("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES ('twice@example.com', ?, '두번제출')
                """, passwordEncoder.encode("Ssafy1234"));
    }

    @Test
    void 같은_계정을_동시에_두_번_제출해도_한_건만_접수되고_나머지는_안내로_끝난다()
            throws Exception {
        int attempts = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            results.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    WebAccountDeletionService.Result result =
                            webAccountDeletionService.request(
                                    "twice@example.com",
                                    "Ssafy1234",
                                    "회원탈퇴",
                                    false
                            );
                    return result.alreadyRequested() ? "STATUS" : "ACCEPTED";
                } catch (BusinessException exception) {
                    return exception.getErrorCode().name();
                } catch (RuntimeException exception) {
                    return "UNEXPECTED " + exception.getClass().getSimpleName();
                }
            }));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> result : results) {
            outcomes.add(result.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(outcomes).containsOnlyOnce("ACCEPTED");
        assertThat(outcomes).allMatch(outcome -> outcome.equals("ACCEPTED")
                || outcome.equals("STATUS")
                || outcome.equals(ErrorCode.MEMBER_ALREADY_WITHDRAWN.name()));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_withdrawal",
                Integer.class
        )).isEqualTo(1);
    }
}
