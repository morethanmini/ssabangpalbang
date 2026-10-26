package com.ssafy.ssabangpalbang.business;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessStatusChangeRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDeleteRequest;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@Tag("postgres")
@Testcontainers
@SpringBootTest(classes = AdminBusinessHttpTest.TestApplication.class, properties = {
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true"
})
class AdminBusinessPostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired AdminBusinessService service;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean AdminWebSessionVerifier adminSessions;
    private final ThreadLocal<Long> sessionActor = new ThreadLocal<>();
    private Long adminId;

    @BeforeEach
    void admin() {
        adminId = newAdmin();
        sessionActor.set(adminId);
        when(adminSessions.requireVerifiedAdminId()).thenAnswer(ignored -> sessionActor.get());
    }

    @AfterEach
    void clearSession() { sessionActor.remove(); }

    @Test
    void flywaySchemaAndReplayKeepDatabasePrecision() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '51' AND success", Long.class))
                .isEqualTo(1L);
        var request = request();
        var first = service.create(request);
        var replay = service.create(request);
        assertThat(first.alreadyCreated()).isFalse();
        assertThat(replay.alreadyCreated()).isTrue();
        assertThat(replay.response()).isEqualTo(first.response());
        assertThat(countAudit(first.response().businessId())).isEqualTo(1);
    }

    @Test
    void concurrentRetriesCreateOneCompanyAndOneAudit() throws Exception {
        var request = request();
        var results = runTogether(() -> service.create(request), () -> service.create(request));
        assertThat(results).extracting(AdminBusinessService.CreateResult::alreadyCreated)
                .containsExactlyInAnyOrder(false, true);
        assertThat(results.get(0).response()).isEqualTo(results.get(1).response());
        assertThat(countAudit(results.get(0).response().businessId())).isEqualTo(1);
    }

    @Test
    void competingAdminsCannotSilentlyOverwriteEachOther() throws Exception {
        long other = newAdmin();
        long id = service.create(request()).response().businessId();
        var results = runTogether(() -> editOutcome(adminId, id, "첫 번째 수정"),
                () -> editOutcome(other, id, "두 번째 수정"));
        assertThat(results).containsExactlyInAnyOrder("updated", "conflict");
        assertThat(service.get(id).version()).isEqualTo(1L);
        assertThat(countAudit(id)).isEqualTo(2);
    }

    @Test
    void constraintsRejectDuplicatesAndOrphanAudit() {
        var request = request();
        long id = service.create(request).response().businessId();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_account (created_by_admin_id, business_type, client_request_id, created_at, updated_at)
                VALUES (?, 'MOVING_PARTNER', ?, now(), now())
                """, adminId, request.clientRequestId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_audit_log (business_id, actor_admin_id, action, business_version, created_at)
                VALUES (?, ?, 'CREATE_BUSINESS', 0, now())
                """, Long.MAX_VALUE, adminId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(countAudit(id)).isEqualTo(1);
    }

    @Test
    void databaseAuditErrorRollsBackBothCreateAndUpdate() {
        long id = service.create(request()).response().businessId();
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM business_account", Long.class);
        jdbc.execute("""
                CREATE FUNCTION fail_admin_business_audit() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'simulated audit insert failure'; END; $$
                """);
        try {
            jdbc.execute("""
                    CREATE TRIGGER fail_admin_business_audit BEFORE INSERT ON business_audit_log
                    FOR EACH ROW EXECUTE FUNCTION fail_admin_business_audit()
                    """);
            assertThatThrownBy(() -> service.create(request())).isInstanceOf(RuntimeException.class)
                    .hasStackTraceContaining("simulated audit insert failure");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account", Long.class)).isEqualTo(before);
            assertThatThrownBy(() -> service.update(id, new BusinessUpdateRequest(0L, details("실패할 변경"))))
                    .isInstanceOf(RuntimeException.class).hasStackTraceContaining("simulated audit insert failure");
            assertThatThrownBy(() -> service.changeStatus(id, new BusinessStatusChangeRequest(0L, BusinessStatus.PENDING_REVIEW, "검토")))
                    .isInstanceOf(RuntimeException.class).hasStackTraceContaining("simulated audit insert failure");
            assertThatThrownBy(() -> service.delete(id, new BusinessDeleteRequest(0L, "삭제")))
                    .isInstanceOf(RuntimeException.class).hasStackTraceContaining("simulated audit insert failure");
            assertThat(service.get(id).details().businessName()).isEqualTo("테스트 업체");
            assertThat(service.get(id).version()).isZero();
            assertThat(service.get(id).status()).isEqualTo(BusinessStatus.DRAFT);
            assertThat(countAudit(id)).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS fail_admin_business_audit ON business_audit_log");
            jdbc.execute("DROP FUNCTION fail_admin_business_audit()");
        }
    }

    @Test
    void upgradingV49PreservesOldApplicationsWithoutGrantingAdmin() {
        String db = "be039_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + db);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + db;
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target("49").load().migrate();
        var old = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        long member = old.queryForObject("""
                INSERT INTO member (email, password_hash, nickname) VALUES ('old@example.com', 'unused', 'old') RETURNING id
                """, Long.class);
        long business = old.queryForObject("""
                INSERT INTO business_account (owner_member_id, business_type, client_request_id, created_at, updated_at)
                VALUES (?, 'MOVING_PARTNER', ?, now(), now()) RETURNING id
                """, Long.class, member, UUID.randomUUID());
        long application = old.queryForObject("""
                INSERT INTO business_application (business_id, version, status, created_at, updated_at)
                VALUES (?, 1, 'DRAFT', now(), now()) RETURNING id
                """, Long.class, business);
        old.update("""
                INSERT INTO business_audit_log (business_id, application_id, actor_member_id, action, created_at)
                VALUES (?, ?, ?, 'CREATE_DRAFT', now())
                """, business, application, member);
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load().migrate();
        assertThat(old.queryForObject("SELECT created_by_member_id FROM business_account WHERE id = ?", Long.class, business))
                .isEqualTo(member);
        assertThat(old.queryForObject("SELECT status FROM business_application WHERE id = ?", String.class, application))
                .isEqualTo("DRAFT");
        assertThat(old.queryForObject("SELECT application_id FROM business_audit_log WHERE business_id = ?", Long.class, business))
                .isEqualTo(application);
        assertThat(old.queryForObject("SELECT COUNT(*) FROM admin_member", Long.class)).isZero();
        assertThat(old.queryForObject("SELECT COUNT(*) FROM business_account WHERE business_name IS NOT NULL", Long.class)).isZero();
    }

    @Test
    void deleteAndStatusChangeCannotBothWinTheSameVersion() throws Exception {
        long other = newAdmin();
        long id = service.create(request()).response().businessId();
        var outcomes = runTogether(() -> lifecycleOutcome(adminId, id, true),
                () -> lifecycleOutcome(other, id, false));
        assertThat(outcomes).containsExactlyInAnyOrder("changed", "rejected");
        assertThat(jdbc.queryForObject("SELECT row_version FROM business_account WHERE id = ?", Long.class, id)).isEqualTo(1);
        assertThat(countAudit(id)).isEqualTo(2);
    }

    @Test
    void logicalDeletePreservesForeignKeysAndDatabaseConstraints() {
        long id = service.create(request()).response().businessId();
        long application = jdbc.queryForObject("""
                INSERT INTO business_application(business_id, version, status, created_at, updated_at)
                VALUES (?, 1, 'DRAFT', now(), now()) RETURNING id
                """, Long.class, id);
        service.delete(id, new BusinessDeleteRequest(0L, "기존 이력 보존"));
        assertThat(jdbc.queryForObject("SELECT business_id FROM business_application WHERE id = ?", Long.class, application)).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account WHERE id = ? AND deleted_at IS NOT NULL", Long.class, id))
                .isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("UPDATE business_account SET deleted_by_admin_id = NULL WHERE id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE business_account SET status = 'UNKNOWN' WHERE id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_audit_log(business_id, actor_admin_id, action, business_version,
                  from_status, to_status, reason, created_at)
                VALUES (?, ?, 'CHANGE_BUSINESS_STATUS', 2, 'DRAFT', 'ACTIVE', ' ', now())
                """, id, adminId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void upgradingV50KeepsCompanyUnpublishedAndOldAuditIntact() {
        String db = "be039_v50_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + db);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + db;
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target("50").load().migrate();
        var old = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        long member = old.queryForObject("""
                INSERT INTO member(email, password_hash, nickname) VALUES ('v39@example.com', 'unused', 'v39') RETURNING id
                """, Long.class);
        long business = old.queryForObject("""
                INSERT INTO business_account(created_by_member_id, updated_by_member_id, business_type,
                  client_request_id, business_name, contact_name, contact_phone, request_fingerprint,
                  created_at, updated_at)
                VALUES (?, ?, 'MOVING_PARTNER', ?, '기존 업체', '담당자', '01012345678', ?, now(), now()) RETURNING id
                """, Long.class, member, member, UUID.randomUUID(), "a".repeat(64));
        old.update("""
                INSERT INTO business_audit_log(business_id, actor_member_id, action, business_version, created_at)
                VALUES (?, ?, 'CREATE_BUSINESS', 0, now())
                """, business, member);
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load().migrate();
        assertThat(old.queryForObject("SELECT status FROM business_account WHERE id = ?", String.class, business)).isEqualTo("DRAFT");
        assertThat(old.queryForObject("SELECT deleted_at FROM business_account WHERE id = ?", java.sql.Timestamp.class, business)).isNull();
        assertThat(old.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id = ? AND reason IS NULL", Long.class, business))
                .isEqualTo(1);
        assertThat(old.queryForObject("SELECT COUNT(*) FROM admin_member", Long.class)).isZero();
    }

    @Test
    void upgradingAppliedV51AndV52PreservesHistoryAndExistingBusiness() {
        String db = "be039_v52_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + db);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + db;
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target("52").load().migrate();
        var old = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        var appliedV51 = old.queryForMap("SELECT * FROM flyway_schema_history WHERE version = '51'");
        var appliedV52 = old.queryForMap("SELECT * FROM flyway_schema_history WHERE version = '52'");
        assertThat(appliedV51).containsEntry("script", "V51__business_lifecycle_and_soft_delete.sql")
                .containsEntry("checksum", 415702483);
        assertThat(appliedV52).containsEntry("script", "V52__add_field_record_transcript_segment.sql")
                .containsEntry("checksum", 1869457710);
        long member = old.queryForObject("""
                INSERT INTO member(email, password_hash, nickname) VALUES ('v52@example.com', 'unused', 'v52') RETURNING id
                """, Long.class);
        long business = old.queryForObject("""
                INSERT INTO business_account(created_by_member_id, updated_by_member_id, business_type,
                  client_request_id, business_name, contact_name, contact_phone, request_fingerprint,
                  status, created_at, updated_at)
                VALUES (?, ?, 'MOVING_PARTNER', ?, 'existing business', 'contact', '01012345678', ?,
                  'SUSPENDED', now(), now()) RETURNING id
                """, Long.class, member, member, UUID.randomUUID(), "b".repeat(64));
        var latest = Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load();
        latest.migrate();
        latest.validate();
        assertThat(old.queryForMap("SELECT * FROM flyway_schema_history WHERE version = '51'")).isEqualTo(appliedV51);
        assertThat(old.queryForMap("SELECT * FROM flyway_schema_history WHERE version = '52'")).isEqualTo(appliedV52);
        assertThat(old.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '53'", Long.class)).isZero();
        assertThat(old.queryForObject("SELECT status FROM business_account WHERE id = ?", String.class, business))
                .isEqualTo("SUSPENDED");
        assertThat(old.queryForObject("SELECT created_by_member_id FROM business_account WHERE id = ?", Long.class, business))
                .isEqualTo(member);
    }

    private String lifecycleOutcome(long actor, long id, boolean delete) {
        sessionActor.set(actor);
        try {
            if (delete) service.delete(id, new BusinessDeleteRequest(0L, "삭제 경합"));
            else service.changeStatus(id, new BusinessStatusChangeRequest(0L, BusinessStatus.PENDING_REVIEW, "검토 경합"));
            return "changed";
        } catch (BusinessException error) {
            if (error.getErrorCode() == ErrorCode.BUSINESS_VERSION_CONFLICT || error.getErrorCode() == ErrorCode.BUSINESS_NOT_FOUND) {
                return "rejected";
            }
            throw error;
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deleteAndCreateReplayRespectBothCommitOrders(boolean deleteFirst) throws Exception {
        long other = newAdmin();
        var request = request();
        long id = service.create(request).response().businessId();
        Callable<String> remove = () -> {
            sessionActor.set(other);
            service.delete(id, new BusinessDeleteRequest(0L, "삭제"));
            return "deleted";
        };
        Callable<String> replay = () -> {
            sessionActor.set(adminId);
            try {
                var result = service.create(request);
                assertThat(result.alreadyCreated()).isTrue();
                assertThat(result.response().businessId()).isEqualTo(id);
                return "replayed";
            } catch (BusinessException error) {
                assertThat(error.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_DELETED);
                return "deleted-retry";
            }
        };
        var outcomes = deleteFirst ? runOrdered(remove, replay) : runOrdered(replay, remove);
        assertThat(outcomes).containsExactly(deleteFirst ? "deleted" : "replayed",
                deleteFirst ? "deleted-retry" : "deleted");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account WHERE created_by_admin_id = ? AND client_request_id = ?",
                Long.class, adminId, request.clientRequestId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account WHERE id = ? AND deleted_at IS NOT NULL", Long.class, id))
                .isEqualTo(1);
        assertThat(countAudit(id)).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void statusAndProfileUpdateRespectBothCommitOrders(boolean statusFirst) throws Exception {
        long other = newAdmin();
        long id = service.create(request()).response().businessId();
        Callable<String> change = () -> lifecycleOutcome(adminId, id, false);
        Callable<String> edit = () -> editOutcome(other, id, "동시 수정");
        var outcomes = statusFirst ? runOrdered(change, edit) : runOrdered(edit, change);
        assertThat(outcomes).containsExactly(statusFirst ? "changed" : "updated", statusFirst ? "conflict" : "rejected");
        assertThat(jdbc.queryForObject("SELECT row_version FROM business_account WHERE id = ?", Long.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM business_account WHERE id = ?", String.class, id))
                .isEqualTo(statusFirst ? "PENDING_REVIEW" : "DRAFT");
        assertThat(jdbc.queryForObject("SELECT business_name FROM business_account WHERE id = ?", String.class, id))
                .isEqualTo(statusFirst ? "테스트 업체" : "동시 수정");
        assertThat(countAudit(id)).isEqualTo(2);
    }

    // Keep the first mutation's transaction open until the second operation has started.
    // No sleeps: both commit orders are controlled explicitly by latches and row locks.
    private <T> List<T> runOrdered(Callable<T> first, Callable<T> second) throws Exception {
        var applied = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        return runTogether(() -> new TransactionTemplate(transactionManager).execute(transaction -> {
            try {
                T result = first.call();
                applied.countDown();
                assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
                return result;
            } catch (Exception error) {
                throw new IllegalStateException(error);
            } finally {
                applied.countDown();
            }
        }), () -> {
            assertThat(applied.await(10, TimeUnit.SECONDS)).isTrue();
            started.countDown();
            return second.call();
        });
    }

    private Long newAdmin() {
        String suffix = UUID.randomUUID().toString();
        long id = members.saveAndFlush(new Member(suffix + "@example.com", "unused", suffix)).getId();
        jdbc.update("INSERT INTO admin_account(id,login_id,password_hash,name) VALUES (?,?,\'unused\',\'test\')", id, suffix);
        jdbc.update("INSERT INTO admin_account_permission(admin_account_id,permission) VALUES (?,\'BM\')", id);
        return id;
    }
    private BusinessDetails details(String name) {
        return new BusinessDetails(BusinessType.MOVING_PARTNER, name, null, "담당자", "010-1234-5678", null);
    }
    private BusinessCreateRequest request() { return new BusinessCreateRequest(UUID.randomUUID(), details("테스트 업체")); }
    private long countAudit(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id = ?", Long.class, id);
    }
    private String editOutcome(Long actor, long id, String name) {
        try {
            sessionActor.set(actor);
            service.update(id, new BusinessUpdateRequest(0L, details(name)));
            return "updated";
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.BUSINESS_VERSION_CONFLICT) return "conflict";
            throw exception;
        }
    }
    private <T> List<T> runTogether(Callable<T> first, Callable<T> second) throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<T> a = () -> {
                sessionActor.set(adminId);
                try { ready.countDown(); start.await(10, TimeUnit.SECONDS); return first.call(); }
                finally { sessionActor.remove(); }
            };
            Callable<T> b = () -> {
                sessionActor.set(adminId);
                try { ready.countDown(); start.await(10, TimeUnit.SECONDS); return second.call(); }
                finally { sessionActor.remove(); }
            };
            var one = pool.submit(a);
            var two = pool.submit(b);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }
}
