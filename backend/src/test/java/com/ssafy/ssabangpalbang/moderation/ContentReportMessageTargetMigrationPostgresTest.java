package com.ssafy.ssabangpalbang.moderation;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BE-034 V92(신고 대상 CHECK에 MESSAGE 추가)이 바로 앞 버전까지 적용된 DB에 올라가고 기존 신고 행을 바꾸지 않는지 확인한다.
 * 앞 버전은 파일 목록에서 V92 아래 최고 번호로 고른다(develop 병합 뒤에는 V91).
 */
@Tag("postgres")
@Testcontainers
class ContentReportMessageTargetMigrationPostgresTest {

    private static final MigrationVersion V92 = MigrationVersion.fromVersion("92");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @Test
    void v91AppliesOnPreviousVersionDatabaseWithoutChangingReports() {
        String url = createDatabase();
        String previous = previousVersion(url);
        migrate(url, previous);
        JdbcTemplate db = jdbc(url);
        assertThat(applied(db, "92")).isZero();
        Long authorId = insertMember(db, "author@example.test", "작성자");
        Long reporterId = insertMember(db, "reporter@example.test", "신고자");
        Long postId = db.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '제목', '본문')
                RETURNING id
                """, Long.class, authorId);
        db.update("""
                INSERT INTO content_report (reporter_id, target_type, target_id, target_owner_id, reason, snapshot)
                VALUES (?, 'POST', ?, ?, 'SPAM', '제목\n\n본문')
                """, reporterId, postId, authorId);
        // 앞 버전 CHECK는 MESSAGE를 막는다.
        assertThatThrownBy(() -> insertMessageReport(db, reporterId, authorId, 81L))
                .hasMessageContaining("ck_content_report_target_type");
        List<Map<String, Object>> before = db.queryForList("SELECT * FROM content_report ORDER BY id");

        // V92까지만 올린다. 뒤 버전이 칸을 더해도(V105 decision_id) 이 비교가 깨지지 않게.
        migrate(url, "92");

        assertThat(applied(db, "92")).isOne();
        assertThat(db.queryForList("SELECT * FROM content_report ORDER BY id")).isEqualTo(before);
        insertMessageReport(db, reporterId, authorId, 81L);
        assertThat(db.queryForObject(
                "SELECT count(*) FROM content_report WHERE target_type = 'MESSAGE'", Integer.class
        )).isOne();
        assertThatThrownBy(() -> db.update("""
                INSERT INTO content_report (reporter_id, target_type, target_id, reason)
                VALUES (?, 'NOTIFICATION', 1, 'SPAM')
                """, reporterId))
                .hasMessageContaining("ck_content_report_target_type");
    }

    private static void insertMessageReport(JdbcTemplate db, Long reporterId, Long ownerId, Long targetId) {
        db.update("""
                INSERT INTO content_report (reporter_id, target_type, target_id, target_owner_id, reason, snapshot)
                VALUES (?, 'MESSAGE', ?, ?, 'ABUSE', '원문')
                """, reporterId, targetId, ownerId);
    }

    private static Long insertMember(JdbcTemplate db, String email, String nickname) {
        return db.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }

    /** V92 바로 아래 버전. Flyway 무료판은 없는 target을 허용하지 않아 실제 파일에서 고른다. */
    private static String previousVersion(String url) {
        MigrationInfo[] all = flyway(url, null).info().all();
        return Arrays.stream(all)
                .map(MigrationInfo::getVersion)
                .filter(version -> version != null && version.compareTo(V92) < 0)
                .max(MigrationVersion::compareTo)
                .orElseThrow()
                .getVersion();
    }

    private static String createDatabase() {
        JdbcTemplate root = jdbc(POSTGRES.getJdbcUrl());
        String database = "content_report_v91_" + UUID.randomUUID().toString().replace("-", "");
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

    private static Integer applied(JdbcTemplate db, String version) {
        return db.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = ? AND success",
                Integer.class,
                version
        );
    }

    private static Flyway flyway(String url, String target) {
        var config = Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration");
        if (target != null) {
            config.target(target);
        }
        return config.load();
    }

    private static void migrate(String url, String target) {
        flyway(url, target).migrate();
    }
}
