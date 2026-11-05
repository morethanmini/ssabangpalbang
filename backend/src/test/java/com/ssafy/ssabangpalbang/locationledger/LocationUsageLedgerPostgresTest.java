package com.ssafy.ssabangpalbang.locationledger;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.locationledger.config.LocationLedgerProperties;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.dto.response.LocationUsageItem;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationLedgerPurgeRepository;
import com.ssafy.ssabangpalbang.locationledger.service.LocationConsentService;
import com.ssafy.ssabangpalbang.locationledger.service.LocationLedgerAuditRecorder;
import com.ssafy.ssabangpalbang.locationledger.service.LocationLedgerPurgeScheduler;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageQueryService;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * BE-032(127) V103: 원장 트리거(23514), 파기 경계와 Q8 시작 위치 해시 삭제, 좌표 컬럼 없음,
 * REQUIRES_NEW 기록이 바깥 롤백 뒤에도 남는지, 동의 스냅샷, 본인 열람 범위, 관리자 감사 action CHECK.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class LocationUsageLedgerPostgresTest {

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
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ApplicationContext context;
    @Autowired LocationUsageRecorder recorder;
    @Autowired LocationConsentService consentService;
    @Autowired LocationUsageQueryService queryService;
    @Autowired LocationLedgerAuditRecorder auditRecorder;
    @Autowired LocationLedgerPurgeRepository purgeRepository;
    @Autowired LocationLedgerProperties properties;

    @MockitoBean RefreshTokenStore refreshTokenStore;

    private Long memberA;
    private Long memberB;

    @BeforeEach
    void setUp() {
        LocationLedgerTestSupport.deleteAll(jdbcTemplate);
        jdbcTemplate.update("DELETE FROM location_ledger_view_audit");
        jdbcTemplate.update("DELETE FROM admin_account WHERE login_id LIKE 'be032-%'");
        jdbcTemplate.update("DELETE FROM field_visit_start_request");
        jdbcTemplate.update("DELETE FROM field_participant");
        jdbcTemplate.update("DELETE FROM field_session");
        jdbcTemplate.update("DELETE FROM study");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'BE032%'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 'be032-%'");
        memberA = insertMember("be032-a@test.local", "be032a");
        memberB = insertMember("be032-b@test.local", "be032b");
    }

    @Test
    void V103_원장과_동의_이력에_좌표_해시_거리_주소_컬럼이_없다() {
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name IN ('location_usage_ledger', 'location_consent_event')
                """, String.class);
        assertThat(columns).isNotEmpty();
        assertThat(columns).noneMatch(name -> name.matches(
                ".*(lat|lng|lon|coord|distance|fingerprint|address|accuracy).*"));
    }

    @Test
    void 원장은_UPDATE와_플래그_없는_DELETE를_23514로_거부하고_행이_그대로다() {
        recorder.record(memberA, LocationUsagePurpose.HOME_WEATHER, LocationUsageOutcome.USED, null, null);
        Map<String, Object> before = jdbcTemplate.queryForMap("SELECT * FROM location_usage_ledger");

        for (String sql : List.of(
                "UPDATE location_usage_ledger SET outcome = 'RECEIVED_UNUSED'",
                "DELETE FROM location_usage_ledger"
        )) {
            assertThat(sqlState(() -> jdbcTemplate.execute(sql))).as(sql).isEqualTo("23514");
        }
        assertThat(jdbcTemplate.queryForMap("SELECT * FROM location_usage_ledger")).isEqualTo(before);
    }

    @Test
    void 플래그를_켠_트랜잭션에서도_UPDATE는_23514로_거부한다() {
        recorder.record(memberA, LocationUsagePurpose.HOME_WEATHER, LocationUsageOutcome.USED, null, null);
        Map<String, Object> before = jdbcTemplate.queryForMap("SELECT * FROM location_usage_ledger");

        String state = sqlState(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.execute("SET LOCAL ssabangpalbang.location_ledger_purge = 'on'");
            jdbcTemplate.execute("UPDATE location_usage_ledger SET outcome = 'RECEIVED_UNUSED'");
        }));

        assertThat(state).isEqualTo("23514");
        assertThat(jdbcTemplate.queryForMap("SELECT * FROM location_usage_ledger")).isEqualTo(before);
    }

    @Test
    void 플래그를_켠_트랜잭션의_DELETE는_허용하고_플래그는_트랜잭션_밖으로_새지_않는다() {
        recorder.record(memberA, LocationUsagePurpose.HOME_WEATHER, LocationUsageOutcome.USED, null, null);
        recorder.record(memberB, LocationUsagePurpose.CHATBOT_LOCATION, LocationUsageOutcome.RECEIVED_UNUSED, null, null);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.execute("SET LOCAL ssabangpalbang.location_ledger_purge = 'on'");
            jdbcTemplate.execute("DELETE FROM location_usage_ledger WHERE member_id = " + memberA);
        });

        assertThat(count("location_usage_ledger")).isOne();
        assertThat(sqlState(() -> jdbcTemplate.execute("DELETE FROM location_usage_ledger"))).isEqualTo("23514");
        assertThat(count("location_usage_ledger")).isOne();
    }

    @Test
    void V103에는_TRUNCATE_트리거가_없다() {
        assertThat(jdbcTemplate.queryForList("""
                SELECT tgname FROM pg_trigger
                WHERE tgrelid = 'public.location_usage_ledger'::regclass AND NOT tgisinternal
                """, String.class)).containsExactly("location_usage_ledger_guard");
    }

    @Test
    void 동의_이력은_UPDATE만_거부하고_DELETE는_허용한다() {
        consentService.agree(memberA, "gps-location-v1");

        assertThat(sqlState(() -> jdbcTemplate.execute(
                "UPDATE location_consent_event SET notice_version = 'x'"))).isEqualTo("23514");
        assertThat(jdbcTemplate.update("DELETE FROM location_consent_event WHERE member_id = ?", memberA)).isOne();
    }

    @Test
    void 바깥_트랜잭션이_롤백돼도_원장_행은_남는다() {
        TransactionTemplate outer = new TransactionTemplate(transactionManager);
        outer.executeWithoutResult(status -> {
            // 임장 시작처럼 회원 행을 잠근 상태에서도 원장 INSERT(FK KEY SHARE)는 막히지 않는다.
            jdbcTemplate.queryForObject("SELECT id FROM member WHERE id = ? FOR NO KEY UPDATE", Long.class, memberA);
            recorder.record(memberA, LocationUsagePurpose.FIELD_VISIT_START_CHECK,
                    LocationUsageOutcome.OUT_OF_RANGE, 7L, null);
            status.setRollbackOnly();
        });

        assertThat(jdbcTemplate.queryForMap("""
                SELECT purpose, processing_type, outcome, study_id, field_session_id,
                       consent_state, consent_event_id, recipient
                FROM location_usage_ledger WHERE member_id = ?
                """, memberA))
                .containsEntry("purpose", "FIELD_VISIT_START_CHECK")
                .containsEntry("processing_type", "USE")
                .containsEntry("outcome", "OUT_OF_RANGE")
                .containsEntry("study_id", 7L)
                .containsEntry("field_session_id", null)
                .containsEntry("consent_state", "NONE")
                .containsEntry("consent_event_id", null)
                .containsEntry("recipient", null);
    }

    @Test
    void 동의_동의_철회_뒤_원장_행은_WITHDRAWN과_철회_이벤트_ID를_남긴다() {
        consentService.agree(memberA, "gps-location-v1");
        consentService.agree(memberA, "gps-location-v1");
        consentService.withdraw(memberA);

        assertThat(jdbcTemplate.queryForList(
                "SELECT event_type FROM location_consent_event WHERE member_id = ? ORDER BY id",
                String.class, memberA)).containsExactly("AGREED", "WITHDRAWN");
        var current = consentService.get(memberA);
        assertThat(current.state().name()).isEqualTo("WITHDRAWN");
        assertThat(current.noticeVersion()).isEqualTo("gps-location-v1");

        recorder.record(memberA, LocationUsagePurpose.FIELD_VISIT_START_CHECK,
                LocationUsageOutcome.WITHIN_RANGE, 7L, null);
        Long withdrawnId = jdbcTemplate.queryForObject(
                "SELECT id FROM location_consent_event WHERE member_id = ? AND event_type = 'WITHDRAWN'",
                Long.class, memberA);
        assertThat(jdbcTemplate.queryForMap(
                "SELECT consent_state, consent_event_id, consent_version FROM location_usage_ledger WHERE member_id = ?",
                memberA))
                .containsEntry("consent_state", "WITHDRAWN")
                .containsEntry("consent_event_id", withdrawnId)
                .containsEntry("consent_version", "gps-location-v1");
    }

    @Test
    void 본인_열람은_자기_행만_최신순으로_준다() {
        for (int i = 0; i < 3; i++) {
            insertLedger(memberA, i + " days");
            insertLedger(memberB, i + " days");
        }

        PageResponse<LocationUsageItem> page = queryService.getMine(memberA, 0, 20);

        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.content()).hasSize(3);
        List<Long> ownIds = jdbcTemplate.queryForList(
                "SELECT id FROM location_usage_ledger WHERE member_id = ? ORDER BY occurred_at DESC, id DESC",
                Long.class, memberA);
        assertThat(page.content()).extracting(LocationUsageItem::recordId).containsExactlyElementsOf(ownIds);
    }

    @Test
    void 관리자_열람과_거부가_location_ledger_view_audit에_남고_admin_audit_log는_그대로다() {
        Long adminId = jdbcTemplate.queryForObject("""
                INSERT INTO admin_account (login_id, password_hash, name) VALUES ('be032-admin', 'unused', '관리자')
                RETURNING id
                """, Long.class);
        AdminPrincipal admin = new AdminPrincipal(adminId, "be032-admin", "관리자", Set.of());

        auditRecorder.recordDenied(admin, memberA, "203.0.113.5");
        auditRecorder.recordViewed(admin, memberA, "203.0.113.5");

        assertThat(jdbcTemplate.queryForList("""
                SELECT action || '/' || login_id || '/' || COALESCE(ip_address, '-')
                FROM location_ledger_view_audit
                WHERE admin_account_id = ? AND target_member_id = ?
                ORDER BY id
                """, String.class, adminId, memberA))
                .containsExactly("LOCATION_LEDGER_VIEW_DENIED/be032-admin/203.0.113.5",
                        "LOCATION_LEDGER_VIEWED/be032-admin/203.0.113.5");
        assertThat(count("admin_audit_log WHERE admin_account_id = ?", adminId)).isZero();
        // 거부는 회원 존재 확인 전에 남으므로 없는 회원 ID도 받는다(FK 없음).
        auditRecorder.recordDenied(admin, 999_999_999L, null);
        assertThat(count("location_ledger_view_audit WHERE target_member_id = 999999999")).isOne();
        // admin_audit_log CHECK는 V103에서 바꾸지 않았다.
        assertThat(sqlState(() -> jdbcTemplate.update(
                "INSERT INTO admin_audit_log (admin_account_id, login_id, action) VALUES (?, 'be032-admin', 'LOCATION_LEDGER_VIEWED')",
                adminId))).isEqualTo("23514");
    }

    @Test
    void 파기는_보존_기간이_지난_행만_배치_크기만큼_지운다() {
        for (int i = 0; i < 3; i++) {
            insertLedger(memberA, "181 days");
        }
        for (int i = 0; i < 2; i++) {
            insertLedger(memberA, "179 days");
        }

        scheduler(180, 1000).purge();

        assertThat(count("location_usage_ledger")).isEqualTo(2);
        assertThat(count("location_usage_ledger WHERE occurred_at <= now() - interval '180 days'")).isZero();

        for (int i = 0; i < 3; i++) {
            insertLedger(memberB, "200 days");
        }
        scheduler(180, 2).purge();
        assertThat(count("location_usage_ledger WHERE member_id = ?", memberB)).isEqualTo(1);
    }

    @Test
    void 파기는_종료_30일이_지난_세션의_시작_위치_해시만_지운다() {
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE032', '테스트 아파트', 127.0, 37.5) RETURNING id
                """, Long.class);
        Long oldSession = endedSession(apartmentId, "31 days");
        Long recentSession = endedSession(apartmentId, "10 days");
        insertStartRequest(oldSession, memberA, "old-a");
        insertStartRequest(oldSession, memberB, "old-b");
        insertStartRequest(recentSession, memberA, "recent-a");

        scheduler(180, 1000).purge();

        assertThat(jdbcTemplate.queryForList(
                "SELECT client_request_id FROM field_visit_start_request", String.class))
                .containsExactly("recent-a");
    }

    @Test
    void 파기_플래그가_꺼진_기본_컨텍스트에는_스케줄러_빈이_없다() {
        assertThat(properties.purge().enabled()).isFalse();
        assertThat(context.getBeanProvider(LocationLedgerPurgeScheduler.class).getIfAvailable()).isNull();
    }

    private LocationLedgerPurgeScheduler scheduler(int retentionDays, int batchSize) {
        return new LocationLedgerPurgeScheduler(
                purgeRepository,
                new LocationLedgerProperties(retentionDays, Set.of(), 30,
                        new LocationLedgerProperties.Purge(true, "0 30 * * * *", batchSize)),
                transactionManager
        );
    }

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname, status)
                VALUES (?, 'hash', ?, 'ACTIVE') RETURNING id
                """, Long.class, email, nickname);
    }

    private void insertLedger(Long memberId, String age) {
        jdbcTemplate.update("""
                INSERT INTO location_usage_ledger (member_id, purpose, processing_type, outcome, consent_state, occurred_at)
                VALUES (?, 'HOME_WEATHER', 'USE', 'USED', 'NONE', now() - CAST(? AS interval))
                """, memberId, age);
    }

    private Long endedSession(Long apartmentId, String endedAgo) {
        Long studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '스터디', '목표', 4, 'COMPLETED') RETURNING id
                """, Long.class, apartmentId, memberA);
        return jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, ended_at)
                VALUES (?, 'ENDED', now() - CAST(? AS interval)) RETURNING id
                """, Long.class, studyId, endedAgo);
    }

    private void insertStartRequest(Long sessionId, Long memberId, String clientRequestId) {
        Long participantId = jdbcTemplate.queryForObject("""
                INSERT INTO field_participant (session_id, member_id, status, ended_at)
                VALUES (?, ?, 'ENDED', now()) RETURNING id
                """, Long.class, sessionId, memberId);
        jdbcTemplate.update("""
                INSERT INTO field_visit_start_request (
                    member_id, study_id, session_id, participant_id, client_request_id, request_fingerprint
                ) SELECT ?, s.study_id, s.id, ?, ?, 'location-hash' FROM field_session s WHERE s.id = ?
                """, memberId, participantId, clientRequestId, sessionId);
    }

    private int count(String fromWhere, Object... args) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class, args);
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
