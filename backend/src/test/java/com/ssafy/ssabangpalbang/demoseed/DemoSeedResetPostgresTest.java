package com.ssafy.ssabangpalbang.demoseed;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * 데모 리셋(`TRUNCATE … RESTART IDENTITY CASCADE`)이 위치정보 이용 기록 원장(V101) 트리거에 막히지 않는지 본다(BE-032 리뷰 B1).
 *
 * <p>{@code DemoSeedResetService}는 demoseed 프로필 전용이고 그 프로필은 시딩 러너가 앱을 종료시키므로,
 * test 프로필 컨텍스트에서 서비스를 직접 만들고 실제 리셋처럼 한 트랜잭션 안에서 호출한다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class DemoSeedResetPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile("ssabangpalbang-postgres-test", false)
                .withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(DockerImageName.parse(imageId).asCompatibleSubstituteFor("postgres"))
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;

    @MockitoBean RefreshTokenStore refreshTokenStore;

    @Test
    void 원장_행이_있어도_리셋이_성공하고_보존_테이블은_남는다() {
        Long memberId = jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname, status)
                VALUES ('demo-reset@test.local', 'hash', 'demoreset', 'ACTIVE') RETURNING id
                """, Long.class);
        jdbcTemplate.update("""
                INSERT INTO location_usage_ledger (member_id, purpose, processing_type, outcome, consent_state)
                VALUES (?, 'HOME_WEATHER', 'USE', 'USED', 'NONE')
                """, memberId);
        jdbcTemplate.update("""
                INSERT INTO location_consent_event (member_id, event_type, notice_version)
                VALUES (?, 'AGREED', 'gps-location-v1')
                """, memberId);
        jdbcTemplate.update("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('DEMORESET', '보존 아파트', 127.0, 37.5)
                """);

        DemoSeedResetService resetService = new DemoSeedResetService(entityManager);
        new TransactionTemplate(transactionManager).executeWithoutResult(
                status -> resetService.reset(DemoSeedResetService.RESET_TOKEN)
        );

        assertThat(count("location_usage_ledger")).isZero();
        assertThat(count("location_consent_event")).isZero();
        assertThat(count("member")).isZero();
        assertThat(count("apartment WHERE complex_code = 'DEMORESET'")).isOne();
    }

    @Test
    void 리셋이_켠_플래그는_그_트랜잭션_밖에서는_남지_않는다() {
        DemoSeedResetService resetService = new DemoSeedResetService(entityManager);
        new TransactionTemplate(transactionManager).executeWithoutResult(
                status -> resetService.reset(DemoSeedResetService.RESET_TOKEN)
        );
        Long memberId = jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname, status)
                VALUES ('demo-reset-2@test.local', 'hash', 'demoreset2', 'ACTIVE') RETURNING id
                """, Long.class);
        jdbcTemplate.update("""
                INSERT INTO location_usage_ledger (member_id, purpose, processing_type, outcome, consent_state)
                VALUES (?, 'HOME_WEATHER', 'USE', 'USED', 'NONE')
                """, memberId);

        assertThat(sqlState(() -> jdbcTemplate.execute("DELETE FROM location_usage_ledger"))).isEqualTo("23514");
        assertThat(sqlState(() -> jdbcTemplate.execute("TRUNCATE location_usage_ledger"))).isEqualTo("23514");
        assertThat(count("location_usage_ledger")).isOne();
    }

    private int count(String fromWhere) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private static String sqlState(Runnable action) {
        Throwable current = catchThrowable(action::run);
        while (current != null) {
            if (current instanceof SQLException exception) {
                return exception.getSQLState();
            }
            current = current.getCause();
        }
        return null;
    }
}
