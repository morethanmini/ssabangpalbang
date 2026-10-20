package com.ssafy.ssabangpalbang.business;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDraftCreateRequest;
import com.ssafy.ssabangpalbang.business.service.BusinessDraftService;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers
@SpringBootTest(classes = BusinessDraftHttpTest.TestApplication.class, properties = {
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true"
})
class BusinessDraftPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired BusinessDraftService service;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JwtTokenProvider tokens;
    private Long memberId;

    @BeforeEach
    void member() {
        String suffix = UUID.randomUUID().toString();
        memberId = members.saveAndFlush(new Member(suffix + "@example.com", "unused", suffix)).getId();
    }

    @Test
    void flywaySchemaSupportsCreateAndReplayWithoutTimestampDrift() {
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '38' AND success", Long.class))
                .isEqualTo(1L);
        var request = request();
        var first = service.create(memberId, request);
        var replay = service.create(memberId, request);
        assertThat(first.alreadyCreated()).isFalse();
        assertThat(replay.alreadyCreated()).isTrue();
        assertThat(replay.response()).isEqualTo(first.response());
        assertOneDraft(first.response().businessId());
    }

    @Test
    void concurrentRetriesCreateExactlyOneDraftAndAudit() throws Exception {
        var request = request();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<BusinessDraftService.CreateResult> create = () -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("start timeout");
                return service.create(memberId, request);
            };
            var first = pool.submit(create);
            var second = pool.submit(create);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var results = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            assertThat(results).extracting(BusinessDraftService.CreateResult::alreadyCreated)
                    .containsExactlyInAnyOrder(false, true);
            assertThat(results.get(0).response()).isEqualTo(results.get(1).response());
            assertOneDraft(results.get(0).response().businessId());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void databaseRejectsDuplicateOwnerRequestAndApplicationVersion() {
        var request = request();
        var result = service.create(memberId, request).response();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_account (owner_member_id, business_type, client_request_id, created_at, updated_at)
                VALUES (?, 'MOVING_PARTNER', ?, now(), now())
                """, memberId, request.clientRequestId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_application (business_id, version, status, created_at, updated_at)
                VALUES (?, 1, 'DRAFT', now(), now())
                """, result.businessId())).isInstanceOf(DataIntegrityViolationException.class);
        assertOneDraft(result.businessId());
    }

    @Test
    void databaseRejectsOrphanedRowsAndInvalidState() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_account (owner_member_id, business_type, client_request_id, created_at, updated_at)
                VALUES (?, 'MOVING_PARTNER', ?, now(), now())
                """, Long.MAX_VALUE, UUID.randomUUID())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_application (business_id, version, status, created_at, updated_at)
                VALUES (?, 1, 'DRAFT', now(), now())
                """, Long.MAX_VALUE)).isInstanceOf(DataIntegrityViolationException.class);
        var result = service.create(memberId, request()).response();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO business_audit_log (business_id, application_id, actor_member_id, action, created_at)
                VALUES (?, ?, ?, 'CREATE_DRAFT', now())
                """, result.businessId(), Long.MAX_VALUE, memberId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE business_application SET status = 'APPROVED' WHERE id = ?",
                result.applicationId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE business_application SET version = 0 WHERE id = ?",
                result.applicationId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseAuditFailureRollsBackEveryWrite() {
        Long accountsBefore = count("business_account");
        Long applicationsBefore = count("business_application");
        Long auditsBefore = count("business_audit_log");
        jdbc.execute("""
                CREATE FUNCTION fail_business_audit_test() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'simulated audit insert failure'; END;
                $$
                """);
        try {
            jdbc.execute("""
                    CREATE TRIGGER fail_business_audit_test BEFORE INSERT ON business_audit_log
                    FOR EACH ROW EXECUTE FUNCTION fail_business_audit_test()
                    """);
            assertThatThrownBy(() -> service.create(memberId, request())).isInstanceOf(RuntimeException.class)
                    .hasStackTraceContaining("simulated audit insert failure");
            assertThat(count("business_account")).isEqualTo(accountsBefore);
            assertThat(count("business_application")).isEqualTo(applicationsBefore);
            assertThat(count("business_audit_log")).isEqualTo(auditsBefore);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS fail_business_audit_test ON business_audit_log");
            jdbc.execute("DROP FUNCTION fail_business_audit_test()");
        }
    }

    private BusinessDraftCreateRequest request() {
        return new BusinessDraftCreateRequest(BusinessType.MOVING_PARTNER, UUID.randomUUID());
    }

    private void assertOneDraft(Long businessId) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account WHERE owner_member_id = ?",
                Long.class, memberId)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_application WHERE business_id = ?",
                Long.class, businessId)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id = ?",
                Long.class, businessId)).isEqualTo(1L);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }
}
