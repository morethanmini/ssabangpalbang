package com.ssafy.ssabangpalbang.business;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
    @MockitoBean JwtTokenProvider tokens;
    private Long adminId;

    @BeforeEach
    void admin() { adminId = newAdmin(); }

    @Test
    void flywaySchemaAndReplayKeepDatabasePrecision() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '39' AND success", Long.class))
                .isEqualTo(1L);
        var request = request();
        var first = service.create(adminId, request);
        var replay = service.create(adminId, request);
        assertThat(first.alreadyCreated()).isFalse();
        assertThat(replay.alreadyCreated()).isTrue();
        assertThat(replay.response()).isEqualTo(first.response());
        assertThat(countAudit(first.response().businessId())).isEqualTo(1);
    }

    @Test
    void concurrentRetriesCreateOneCompanyAndOneAudit() throws Exception {
        var request = request();
        var results = runTogether(() -> service.create(adminId, request), () -> service.create(adminId, request));
        assertThat(results).extracting(AdminBusinessService.CreateResult::alreadyCreated)
                .containsExactlyInAnyOrder(false, true);
        assertThat(results.get(0).response()).isEqualTo(results.get(1).response());
        assertThat(countAudit(results.get(0).response().businessId())).isEqualTo(1);
    }

    @Test
    void competingAdminsCannotSilentlyOverwriteEachOther() throws Exception {
        long other = newAdmin();
        long id = service.create(adminId, request()).response().businessId();
        var results = runTogether(() -> editOutcome(adminId, id, "첫 번째 수정"),
                () -> editOutcome(other, id, "두 번째 수정"));
        assertThat(results).containsExactlyInAnyOrder("updated", "conflict");
        assertThat(service.get(adminId, id).version()).isEqualTo(1L);
        assertThat(countAudit(id)).isEqualTo(2);
    }

    @Test
    void constraintsRejectDuplicatesAndOrphanAudit() {
        var request = request();
        long id = service.create(adminId, request).response().businessId();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_account (created_by_member_id, business_type, client_request_id, created_at, updated_at)
                VALUES (?, 'MOVING_PARTNER', ?, now(), now())
                """, adminId, request.clientRequestId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_audit_log (business_id, actor_member_id, action, business_version, created_at)
                VALUES (?, ?, 'CREATE_BUSINESS', 0, now())
                """, Long.MAX_VALUE, adminId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(countAudit(id)).isEqualTo(1);
    }

    @Test
    void databaseAuditErrorRollsBackBothCreateAndUpdate() {
        long id = service.create(adminId, request()).response().businessId();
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
            assertThatThrownBy(() -> service.create(adminId, request())).isInstanceOf(RuntimeException.class)
                    .hasStackTraceContaining("simulated audit insert failure");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account", Long.class)).isEqualTo(before);
            assertThatThrownBy(() -> service.update(adminId, id, new BusinessUpdateRequest(0L, details("실패할 변경"))))
                    .isInstanceOf(RuntimeException.class).hasStackTraceContaining("simulated audit insert failure");
            assertThat(service.get(adminId, id).details().businessName()).isEqualTo("테스트 업체");
            assertThat(service.get(adminId, id).version()).isZero();
            assertThat(countAudit(id)).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS fail_admin_business_audit ON business_audit_log");
            jdbc.execute("DROP FUNCTION fail_admin_business_audit()");
        }
    }

    @Test
    void upgradingV38PreservesOldApplicationsWithoutGrantingAdmin() {
        String db = "be039_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + db);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + db;
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target("38").load().migrate();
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

    private Long newAdmin() {
        String suffix = UUID.randomUUID().toString();
        long id = members.saveAndFlush(new Member(suffix + "@example.com", "unused", suffix)).getId();
        jdbc.update("INSERT INTO admin_member (member_id, created_at) VALUES (?, now())", id);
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
            service.update(actor, id, new BusinessUpdateRequest(0L, details(name)));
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
            Callable<T> a = () -> { ready.countDown(); start.await(10, TimeUnit.SECONDS); return first.call(); };
            Callable<T> b = () -> { ready.countDown(); start.await(10, TimeUnit.SECONDS); return second.call(); };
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
