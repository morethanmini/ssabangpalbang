package com.ssafy.ssabangpalbang.residenceevidence;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.residenceevidence.domain.DestroyReason;
import com.ssafy.ssabangpalbang.residenceevidence.dto.response.ResidenceEvidenceViewUrlResponse;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.PreparedUpload;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.StoredObject;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.ViewUrl;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceDestructionService;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceDestructionService.DestructionResult;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceFileService;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceFileService.UploadGrant;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceViewService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * INF-007(221) B1·B3·B4·B5 — V88 스키마, 218용 파일 API, 열람 기록 커밋, 파기 작업을 실제 PostgreSQL로 확인한다.
 * 저장소(게이트웨이)는 가짜이고 증빙 바이트·회원은 모두 합성 값이다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.residence-evidence.enabled=true",
        "ssabangpalbang.residence-evidence.gateway.base-url=https://evidence-gateway.example.test",
        "ssabangpalbang.residence-evidence.gateway.token=postgres-test-evidence-token",
        "ssabangpalbang.residence-evidence.storage-hosts=evidence-bucket.example.test",
        "ssabangpalbang.residence-evidence.reviewer-admin-ids=7",
        "ssabangpalbang.residence-evidence.destruction.enabled=true"
})
@ActiveProfiles("test")
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class ResidenceEvidencePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static final AdminPrincipal REVIEWER = new AdminPrincipal(7L, "reviewer7", "심사자", Set.of(AdminPermission.REVIEW));
    private static final AdminPrincipal OTHER_REVIEWER = new AdminPrincipal(8L, "reviewer8", "다른심사자", Set.of(AdminPermission.REVIEW));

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

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ResidenceEvidenceFileService fileService;
    @Autowired ResidenceEvidenceViewService viewService;
    @Autowired ResidenceEvidenceDestructionService destructionService;

    @MockitoBean ResidenceEvidenceStorage storage;
    @MockitoBean RefreshTokenStore refreshTokenStore;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM residence_evidence_access_log");
        jdbc.update("DELETE FROM residence_evidence_file");
        jdbc.update("""
                INSERT INTO admin_account (id, login_id, password_hash, name)
                VALUES (7, 'reviewer7', 'unused', '심사자'), (8, 'reviewer8', 'unused', '다른심사자')
                ON CONFLICT (id) DO NOTHING
                """);
    }

    @Test
    void V88은_V87_DB에_적용되고_열람_기록_테이블만_추가한다() {
        JdbcTemplate root = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        String database = "evidence_v88_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("CREATE DATABASE " + database);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
        migrate(url, "87");
        JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        db.update("INSERT INTO admin_account (id, login_id, password_hash, name) VALUES (7, 'reviewer7', 'unused', '심사자')");
        db.update("INSERT INTO admin_audit_log (admin_account_id, login_id, action, ip_address) VALUES (7, 'reviewer7', 'LOGIN_SUCCEEDED', '203.0.113.1')");
        db.update("""
                INSERT INTO admin_audit_log (admin_account_id, login_id, action, ip_address, target_type, target_id)
                VALUES (7, 'reviewer7', 'REPORT_TARGET_VIEWED', '203.0.113.1', 'POST', 3)
                """);
        List<Map<String, Object>> before = db.queryForList("SELECT * FROM admin_audit_log ORDER BY id");
        assertThat(db.queryForObject("SELECT to_regclass('residence_evidence_file') IS NULL", Boolean.class)).isTrue();

        migrate(url, null);

        assertThat(db.queryForObject(
                "SELECT success FROM flyway_schema_history WHERE version = '88'", Boolean.class)).isTrue();
        assertThat(db.queryForList("SELECT * FROM admin_audit_log ORDER BY id")).isEqualTo(before);
        // admin_audit_log CHECK는 바꾸지 않았다(Q6).
        rejects(db, "INSERT INTO admin_audit_log (admin_account_id, login_id, action) VALUES (7, 'reviewer7', 'EVIDENCE_VIEWED')");
        db.update("""
                INSERT INTO residence_evidence_access_log (admin_account_id, login_id, action, evidence_file_id, ip_address)
                VALUES (7, 'reviewer7', 'EVIDENCE_VIEWED', 999999, '203.0.113.1')
                """);
        rejects(db, """
                INSERT INTO residence_evidence_access_log (admin_account_id, login_id, action, evidence_file_id)
                VALUES (7, 'reviewer7', 'UNKNOWN', 1)
                """);
        rejects(db, """
                INSERT INTO residence_evidence_access_log (admin_account_id, login_id, action, evidence_file_id)
                VALUES (999, 'ghost', 'EVIDENCE_VIEWED', 1)
                """);
    }

    @Test
    void 상태_제약을_지킨다() {
        long member = member("constraint");
        rejects(jdbc, insertSql(member, "'UNKNOWN'", "NULL", "NULL", "NULL", "100"));
        rejects(jdbc, insertSql(member, "'PENDING'", "NULL", "'OTHER'", "NULL", "100"));
        rejects(jdbc, insertSql(member, "'PENDING'", "NULL", "NULL", "NULL", "0"));
        rejects(jdbc, insertSql(member, "'STORED'", "NULL", "NULL", "NULL", "100"));
        rejects(jdbc, insertSql(member, "'DESTROYED'", "'residence-evidence/f/x'", "NULL", "NULL", "100"));
        rejects(jdbc, insertSql(member, "'PENDING'", "NULL", "NULL", "now()", "100"));
        jdbc.update(insertSql(member, "'PENDING'", "NULL", "'UPLOAD_ABANDONED'", "NULL", "100"));
        rejects(jdbc, insertSql(member, "'PENDING'", "NULL", "NULL", "NULL", "100"));
    }

    @Test
    void 업로드_예약_확인_보존_취소() {
        long member = member("owner");
        long other = member("other");
        Instant uploadExpires = Instant.now().plus(Duration.ofMinutes(15)).truncatedTo(ChronoUnit.MICROS);
        when(storage.prepareUpload("image/png", 200_000)).thenReturn(new PreparedUpload(
                "residence-evidence/tmp/flow-upload",
                "https://evidence-bucket.example.test/u?X-Amz-Signature=fake-sig",
                "PUT",
                Map.of("Content-Type", "image/png"),
                uploadExpires
        ));

        UploadGrant grant = fileService.reserveUpload(member, "image/png", 200_000);

        long fileId = grant.fileId();
        assertThat(grant.toString()).doesNotContain("fake-sig").doesNotContain("residence-evidence/");
        assertThat(row(fileId))
                .containsEntry("status", "PENDING")
                .containsEntry("destroy_reason", "UPLOAD_ABANDONED")
                .containsEntry("upload_expires_at", Timestamp.from(uploadExpires))
                .containsEntry("destroy_after", Timestamp.from(uploadExpires.plus(Duration.ofHours(24))));
        fails(ErrorCode.RESIDENCE_EVIDENCE_FILE_INVALID, () -> fileService.reserveUpload(member, "application/pdf", 100));
        fails(ErrorCode.RESIDENCE_EVIDENCE_FILE_INVALID, () -> fileService.reserveUpload(member, "image/png", 10_485_761));
        verify(storage, times(1)).prepareUpload(anyString(), anyLong());

        fails(ErrorCode.RESIDENCE_EVIDENCE_NOT_FOUND, () -> fileService.confirmUpload(other, fileId));
        when(storage.verify("residence-evidence/tmp/flow-upload", "image/png", 200_000))
                .thenReturn(new StoredObject("residence-evidence/final/flow-object", "image/png", 200_000, "etag-1"));
        assertThat(fileService.confirmUpload(member, fileId)).isEqualTo(fileId);
        assertThat(fileService.confirmUpload(member, fileId)).isEqualTo(fileId);
        verify(storage, times(1)).verify(anyString(), anyString(), anyLong());
        assertThat(row(fileId))
                .containsEntry("status", "STORED")
                .containsEntry("object_key", "residence-evidence/final/flow-object")
                .containsEntry("content_etag", "etag-1")
                .containsEntry("destroy_after", null)
                .containsEntry("destroy_reason", null);

        Instant early = Instant.parse("2026-11-01T00:00:00Z");
        fileService.scheduleRetention(fileId, Instant.parse("2026-11-10T00:00:00Z"));
        fileService.scheduleRetention(fileId, early);
        fileService.scheduleRetention(fileId, Instant.parse("2026-11-20T00:00:00Z"));
        assertThat(row(fileId))
                .containsEntry("destroy_after", Timestamp.from(early.plus(Duration.ofDays(30))))
                .containsEntry("destroy_reason", "RETENTION_EXPIRED");

        fileService.destroySoon(fileId, DestroyReason.CANCELED);
        assertThat(row(fileId)).containsEntry("destroy_reason", "CANCELED");
        assertThat(destroyAfter(fileId)).isBeforeOrEqualTo(Instant.now());

        // 예약 만료 뒤 확인은 409
        long expired = jdbc.queryForObject(insertSql(member, "'PENDING'", "NULL", "'UPLOAD_ABANDONED'", "NULL", "100")
                .replace("now() + interval '15 minutes'", "now() - interval '1 minute'") + " RETURNING id", Long.class);
        fails(ErrorCode.RESIDENCE_EVIDENCE_UPLOAD_EXPIRED, () -> fileService.confirmUpload(member, expired));

        // DESTROYED 행은 바뀌지 않는다
        jdbc.update("UPDATE residence_evidence_file SET status = 'DESTROYED', destroyed_at = now() WHERE id = ?", fileId);
        Map<String, Object> destroyed = row(fileId);
        fileService.scheduleRetention(fileId, Instant.parse("2026-10-01T00:00:00Z"));
        fileService.destroySoon(fileId, DestroyReason.CANCELED);
        assertThat(row(fileId)).isEqualTo(destroyed);
        fails(ErrorCode.RESIDENCE_EVIDENCE_NOT_FOUND, () -> fileService.scheduleRetention(Long.MAX_VALUE, Instant.now()));
    }

    @Test
    void 업로드_확인_전_심사_확정은_거부하고_확인_뒤에는_보존_예약이_남는다() {
        long member = member("order");
        long fileId = jdbc.queryForObject(insertSql(member, "'PENDING'", "NULL", "'UPLOAD_ABANDONED'", "NULL", "100")
                .replace("residence-evidence/tmp/constraint", "residence-evidence/tmp/order") + " RETURNING id", Long.class);
        jdbc.update("UPDATE residence_evidence_file SET destroy_after = upload_expires_at + interval '24 hours' WHERE id = ?",
                fileId);
        Map<String, Object> pending = row(fileId);

        assertThatThrownBy(() -> fileService.scheduleRetention(fileId, Instant.parse("2026-11-01T00:00:00Z")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(row(fileId)).isEqualTo(pending);

        when(storage.verify("residence-evidence/tmp/order", "image/png", 100))
                .thenReturn(new StoredObject("residence-evidence/final/order", "image/png", 100, "etag-order"));
        fileService.confirmUpload(member, fileId);
        fileService.scheduleRetention(fileId, Instant.parse("2026-11-01T00:00:00Z"));
        assertThat(row(fileId))
                .containsEntry("status", "STORED")
                .containsEntry("destroy_after", Timestamp.from(Instant.parse("2026-12-01T00:00:00Z")))
                .containsEntry("destroy_reason", "RETENTION_EXPIRED");
    }

    @Test
    void 열람_기록은_거부여도_커밋되고_게이트웨이가_실패하면_열람_기록이_없다() {
        long member = member("viewer");
        long fileId = storedFile(member, "view", null, null);
        TransactionTemplate outer = new TransactionTemplate(transactionManager);

        // 바깥 트랜잭션이 롤백돼도 거부 기록은 남는다.
        fails(ErrorCode.RESIDENCE_EVIDENCE_REVIEWER_REQUIRED, () -> outer.execute(status ->
                viewService.issueViewUrl(OTHER_REVIEWER, "203.0.113.8", fileId)));
        assertThat(count("residence_evidence_access_log WHERE action = 'EVIDENCE_VIEW_DENIED' AND admin_account_id = 8 "
                + "AND evidence_file_id = ? AND ip_address = '203.0.113.8' AND login_id = 'reviewer8'", fileId)).isOne();

        when(storage.viewUrl("residence-evidence/final/view"))
                .thenThrow(new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE));
        fails(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE, () -> viewService.issueViewUrl(REVIEWER, "203.0.113.7", fileId));
        assertThat(count("residence_evidence_access_log WHERE action = 'EVIDENCE_VIEWED'")).isZero();

        Instant expiresAt = Instant.now().plusSeconds(300);
        reset(storage);
        when(storage.viewUrl("residence-evidence/final/view"))
                .thenReturn(new ViewUrl("https://evidence-bucket.example.test/o?sig=fake", expiresAt));
        ResidenceEvidenceViewUrlResponse response = viewService.issueViewUrl(REVIEWER, "203.0.113.7", fileId);
        assertThat(response.fileId()).isEqualTo(fileId);
        assertThat(response.expiresAt()).isEqualTo(expiresAt);
        assertThat(count("residence_evidence_access_log WHERE action = 'EVIDENCE_VIEWED' AND admin_account_id = 7 "
                + "AND evidence_file_id = ? AND login_id = 'reviewer7'", fileId)).isOne();

        // 파기 시각이 지난 행은 404이고 게이트웨이를 부르지 않는다.
        jdbc.update("UPDATE residence_evidence_file SET destroy_after = now() - interval '1 second', "
                + "destroy_reason = 'CANCELED' WHERE id = ?", fileId);
        fails(ErrorCode.RESIDENCE_EVIDENCE_NOT_FOUND, () -> viewService.issueViewUrl(REVIEWER, "203.0.113.7", fileId));
        verify(storage, times(1)).viewUrl(anyString());
    }

    @Test
    void 파기_작업은_실패_행만_남기고_재시도한다(CapturedOutput output) {
        long member = member("destroy");
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        long stored = storedFile(member, "a", now.minus(Duration.ofHours(1)), "RETENTION_EXPIRED");
        long abandoned = jdbc.queryForObject("""
                INSERT INTO residence_evidence_file (member_id, status, upload_key, content_type, size_bytes,
                    upload_expires_at, destroy_after, destroy_reason)
                VALUES (?, 'PENDING', 'residence-evidence/tmp/b', 'image/png', 100, ?, ?, 'UPLOAD_ABANDONED')
                RETURNING id
                """, Long.class, member, Timestamp.from(now.minus(Duration.ofHours(25))),
                Timestamp.from(now.minus(Duration.ofHours(1))));
        long flaky = storedFile(member, "c", now.minus(Duration.ofMinutes(1)), "CANCELED");
        long notDue = storedFile(member, "d", now.plus(Duration.ofDays(1)), "RETENTION_EXPIRED");
        doThrow(new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE))
                .doNothing()
                .when(storage).delete("residence-evidence/tmp/c");

        DestructionResult first = destructionService.runOnce(now, 100);

        assertThat(first).isEqualTo(new DestructionResult(2, 1));
        assertThat(row(stored)).containsEntry("status", "DESTROYED").containsEntry("destroyed_at", Timestamp.from(now));
        assertThat(row(abandoned)).containsEntry("status", "DESTROYED");
        assertThat(row(flaky)).containsEntry("status", "STORED").containsEntry("destroyed_at", null);
        assertThat(row(notDue)).containsEntry("status", "STORED");
        verify(storage).delete("residence-evidence/tmp/a");
        verify(storage).delete("residence-evidence/final/a");
        verify(storage).delete("residence-evidence/tmp/b");
        verify(storage, never()).delete("residence-evidence/final/c");
        verify(storage, never()).delete("residence-evidence/tmp/d");

        DestructionResult second = destructionService.runOnce(now, 100);

        assertThat(second).isEqualTo(new DestructionResult(1, 0));
        assertThat(row(flaky)).containsEntry("status", "DESTROYED");
        verify(storage, times(2)).delete("residence-evidence/tmp/c");
        verify(storage, times(1)).delete("residence-evidence/final/c");
        verify(storage, times(1)).delete("residence-evidence/tmp/a");
        String ownLogs = String.join("\n", output.getAll().lines()
                .filter(line -> line.contains("[residence-evidence]"))
                .toList());
        assertThat(ownLogs).contains("fileId=" + flaky).contains("type=BusinessException");
        assertThat(ownLogs).doesNotContain("https://").doesNotContain("residence-evidence/");
    }

    @Test
    void 다른_작업이_잡은_행은_건너뛴다() throws Exception {
        long member = member("lock");
        Instant now = Instant.now();
        long fileId = storedFile(member, "locked", now.minus(Duration.ofMinutes(1)), "CANCELED");

        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (Statement statement = other.createStatement()) {
                statement.execute("SELECT id FROM residence_evidence_file WHERE id = " + fileId + " FOR UPDATE");
            }
            assertThat(destructionService.runOnce(now, 100)).isEqualTo(new DestructionResult(0, 0));
            verify(storage, never()).delete(anyString());
            other.rollback();
        }

        assertThat(destructionService.runOnce(now, 100)).isEqualTo(new DestructionResult(1, 0));
        assertThat(row(fileId)).containsEntry("status", "DESTROYED");
    }

    @Test
    void 심사_확정_30일_뒤_파기_작업은_업로드_키와_최종_키를_한_번씩_지운다() {
        long member = member("retention");
        long fileId = storedFile(member, "retained", null, null);

        fileService.scheduleRetention(fileId, Instant.parse("2026-11-01T00:00:00Z"));
        assertThat(destructionService.runOnce(Instant.parse("2026-11-30T23:59:59Z"), 100))
                .isEqualTo(new DestructionResult(0, 0));
        DestructionResult result = destructionService.runOnce(Instant.parse("2026-12-01T00:00:00Z"), 100);

        assertThat(result).isEqualTo(new DestructionResult(1, 0));
        assertThat(row(fileId)).containsEntry("status", "DESTROYED");
        verify(storage, times(1)).delete("residence-evidence/tmp/retained");
        verify(storage, times(1)).delete("residence-evidence/final/retained");
    }

    private long member(String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'unused', ?)
                RETURNING id
                """, Long.class, prefix + "-" + suffix + "@example.test", "증빙" + suffix);
    }

    private long storedFile(long member, String name, Instant destroyAfter, String reason) {
        return jdbc.queryForObject("""
                INSERT INTO residence_evidence_file (member_id, status, upload_key, object_key, content_type, size_bytes,
                    content_etag, upload_expires_at, destroy_after, destroy_reason)
                VALUES (?, 'STORED', ?, ?, 'image/png', 100, 'etag', now(), ?, ?)
                RETURNING id
                """, Long.class, member, "residence-evidence/tmp/" + name, "residence-evidence/final/" + name,
                destroyAfter == null ? null : Timestamp.from(destroyAfter), reason);
    }

    private static String insertSql(long member, String status, String objectKey, String reason, String destroyedAt, String size) {
        return """
                INSERT INTO residence_evidence_file (member_id, status, upload_key, object_key, content_type, size_bytes,
                    upload_expires_at, destroy_reason, destroyed_at)
                VALUES (%d, %s, 'residence-evidence/tmp/constraint', %s, 'image/png', %s,
                    now() + interval '15 minutes', %s, %s)
                """.formatted(member, status, objectKey, size, reason, destroyedAt);
    }

    private Map<String, Object> row(long fileId) {
        return jdbc.queryForMap("""
                SELECT status, object_key, content_etag, upload_expires_at, destroy_after, destroy_reason, destroyed_at
                FROM residence_evidence_file WHERE id = ?
                """, fileId);
    }

    private Instant destroyAfter(long fileId) {
        return jdbc.queryForObject("SELECT destroy_after FROM residence_evidence_file WHERE id = ?", Timestamp.class, fileId)
                .toInstant();
    }

    private int count(String fromWhere, Object... args) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class, args);
    }

    private static void rejects(JdbcTemplate db, String sql) {
        assertThatThrownBy(() -> db.update(sql)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private static void fails(ErrorCode code, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> assertThat(((BusinessException) exception).getErrorCode()).isEqualTo(code));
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
