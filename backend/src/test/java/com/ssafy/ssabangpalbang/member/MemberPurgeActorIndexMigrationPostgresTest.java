package com.ssafy.ssabangpalbang.member;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** BE-016 V85(notification.actor_id 부분 인덱스)이 빈 DB와 V84 상태 DB 모두에 적용되는지 확인한다. */
@Tag("postgres")
@Testcontainers
class MemberPurgeActorIndexMigrationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @Test
    void v85AppliesOnEmptyDatabase() {
        String url = createDatabase();

        migrate(url, null);

        JdbcTemplate db = jdbc(url);
        assertThat(appliedVersion(db, "85")).isOne();
        assertThat(indexDefinition(db))
                .contains("(actor_id)")
                .contains("WHERE (actor_id IS NOT NULL)");
    }

    @Test
    void v85AppliesOnV84DatabaseWithoutChangingRows() {
        String url = createDatabase();
        migrate(url, "84");
        JdbcTemplate db = jdbc(url);
        Long actorId = db.queryForObject("""
                INSERT INTO member (email, password_hash, nickname, status, deleted_at)
                VALUES ('actor@example.test', 'hash', '보낸회원', 'WITHDRAWN', now())
                RETURNING id
                """, Long.class);
        Long recipientId = db.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES ('recipient@example.test', 'hash', '받은회원')
                RETURNING id
                """, Long.class);
        db.update("""
                INSERT INTO notification (recipient_id, actor_id, type, body, idempotency_key)
                VALUES (?, ?, 'MEMBER_FOLLOWED', '본문', 'v85-follow'),
                       (?, NULL, 'REPORT_COMPLETED', '본문', 'v85-system')
                """, recipientId, actorId, recipientId);
        db.update("""
                INSERT INTO member_withdrawal (
                    member_id, channel, delete_contents, status, requested_at, purge_scheduled_at
                ) VALUES (?, 'APP', FALSE, 'PENDING', now(), now() + INTERVAL '14 days')
                """, actorId);
        List<String> tables = List.of("member", "notification", "member_withdrawal");
        List<List<Map<String, Object>>> before = tables.stream()
                .map(table -> db.queryForList("SELECT * FROM " + table + " ORDER BY id"))
                .toList();

        migrate(url, null);

        assertThat(appliedVersion(db, "85")).isOne();
        assertThat(indexDefinition(db)).contains("WHERE (actor_id IS NOT NULL)");
        for (int i = 0; i < tables.size(); i++) {
            assertThat(db.queryForList("SELECT * FROM " + tables.get(i) + " ORDER BY id"))
                    .as(tables.get(i))
                    .isEqualTo(before.get(i));
        }
    }

    private static String createDatabase() {
        JdbcTemplate root = jdbc(POSTGRES.getJdbcUrl());
        String database = "member_purge_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("CREATE DATABASE " + database);
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + database;
    }

    private static JdbcTemplate jdbc(String url) {
        return new JdbcTemplate(new DriverManagerDataSource(
                url,
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        ));
    }

    private static Integer appliedVersion(JdbcTemplate db, String version) {
        return db.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = ? AND success",
                Integer.class,
                version
        );
    }

    private static String indexDefinition(JdbcTemplate db) {
        return db.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_notification_actor_id'",
                String.class
        );
    }

    private static void migrate(String url, String target) {
        var config = Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration");
        if (target != null) {
            config.target(target);
        }
        config.load().migrate();
    }
}
