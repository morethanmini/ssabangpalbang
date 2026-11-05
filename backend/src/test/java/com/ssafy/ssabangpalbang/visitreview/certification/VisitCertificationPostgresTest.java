package com.ssafy.ssabangpalbang.visitreview.certification;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.Source;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationService.Subject;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationOverrideRequest;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationResponse;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-215(BE-073) 2단계: 스터디 임장 인증 판정(PM-025 #7)과 관리자 보정 이력(#8), 단지 병합 이전(#9)을
 * 실제 PostgreSQL(Flyway 전체 스키마)에서 검증한다.
 */
@Tag("postgres")
@Testcontainers
class VisitCertificationPostgresTest {

    private static final Instant ENDED = Instant.parse("2026-11-01T03:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-05T03:00:00Z");
    private static final String IP = "203.0.113.7";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;
    private static JdbcClient jdbcClient;
    private static TransactionTemplate tx;

    private final AtomicReference<Instant> clockNow = new AtomicReference<>(NOW);
    private VisitCertificationRepository repository;
    private VisitCertificationService service;
    private AdminVisitCertificationService admin;
    private AdminPrincipal principal;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcClient = JdbcClient.create(dataSource);
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @BeforeEach
    void setUp() {
        Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return clockNow.get();
            }
        };
        repository = new VisitCertificationRepository(jdbcClient);
        service = new VisitCertificationService(repository, clock);
        admin = new AdminVisitCertificationService(repository, service);
        long adminId = jdbcTemplate.queryForObject(
                "INSERT INTO admin_account (login_id, password_hash, name) VALUES (?, 'x', '운영자') RETURNING id",
                Long.class, "t215-" + UUID.randomUUID().toString().substring(0, 12));
        principal = new AdminPrincipal(adminId, "t215-admin", "운영자", Set.of(AdminPermission.REVIEW));
    }

    @Test
    void 가입만_한_회원과_예정_단지는_인증이_없고_끝까지_참여한_회원만_인증이다() {
        long apartment = apartment();
        long leader = member();
        long joinedOnly = member();
        long participant = member();
        long stillWalking = member();
        long study = study(apartment, leader);
        jdbcTemplate.update("INSERT INTO study_member (study_id, member_id) VALUES (?, ?)", study, joinedOnly);
        long session = session(study);
        participate(session, participant, "ENDED", ENDED);
        participate(session, stillWalking, "IN_PROGRESS", null);
        long plannedApartment = apartment();
        study(plannedApartment, participant); // 일정만 있는 다른 단지 스터디(세션 없음)

        Map<Long, VisitCertificationBadge> badges = service.badgesFor(apartment, List.of(
                new Subject(joinedOnly, NOW), new Subject(participant, NOW), new Subject(stillWalking, NOW)));

        assertThat(badges.get(joinedOnly)).isEqualTo(VisitCertificationBadge.NONE);
        assertThat(badges.get(stillWalking)).isEqualTo(VisitCertificationBadge.NONE);
        assertThat(badges.get(participant)).isEqualTo(new VisitCertificationBadge(true, true));
        assertThat(service.badgeFor(plannedApartment, participant, NOW)).isEqualTo(VisitCertificationBadge.NONE);
    }

    @Test
    void 작성_당시와_지금을_구분한다_참여_전에_쓴_리뷰는_작성_당시_미인증() {
        long apartment = apartment();
        long member = member();
        participate(session(study(apartment, member)), member, "ENDED", ENDED);

        assertThat(service.badgeFor(apartment, member, ENDED.minusSeconds(3600)))
                .isEqualTo(new VisitCertificationBadge(false, true));
        assertThat(service.badgeFor(apartment, member, ENDED.plusSeconds(60)))
                .isEqualTo(new VisitCertificationBadge(true, true));
    }

    @Test
    void 관리자_회수_인정_해제가_이력으로_쌓이고_판정이_바뀐다() {
        long apartment = apartment();
        long member = member();
        participate(session(study(apartment, member)), member, "ENDED", ENDED);

        AdminVisitCertificationResponse before = admin.view(principal, IP, member, apartment);
        assertThat(before.certified()).isTrue();
        assertThat(before.source()).isEqualTo(Source.PARTICIPATION);
        assertThat(before.participations()).hasSize(1);
        assertThat(before.overrides()).isEmpty();

        AdminVisitCertificationResponse revoked = override(member, apartment, VisitCertificationAction.REVOKE, " 대리 참여 확인 ");
        assertThat(revoked.certified()).isFalse();
        assertThat(revoked.changed()).isTrue();
        assertThat(revoked.source()).isEqualTo(Source.ADMIN_REVOKE);
        assertThat(revoked.participated()).isTrue();
        assertThat(revoked.overrides()).singleElement().satisfies(history -> {
            assertThat(history.reason()).isEqualTo("대리 참여 확인");
            assertThat(history.adminLoginId()).isEqualTo("t215-admin");
            assertThat(history.createdAt()).isNotNull();
        });
        // 대리 참여 회수는 참여 사실의 정정이라 회수 전에 쓴 리뷰도 작성 당시 미인증이 된다
        assertThat(service.badgeFor(apartment, member, ENDED.plusSeconds(60))).isEqualTo(VisitCertificationBadge.NONE);

        AdminVisitCertificationResponse resent = override(member, apartment, VisitCertificationAction.REVOKE, "다시 누름");
        assertThat(resent.overrides()).hasSize(1);
        assertThat(resent.changed()).isFalse();

        AdminVisitCertificationResponse cleared = override(member, apartment, VisitCertificationAction.CLEAR, "오판 정정");
        assertThat(cleared.certified()).isTrue();
        assertThat(cleared.source()).isEqualTo(Source.PARTICIPATION);
        assertThat(cleared.overrides()).extracting(AdminVisitCertificationResponse.OverrideHistory::action)
                .containsExactly(VisitCertificationAction.REVOKE, VisitCertificationAction.CLEAR);
        // BE-071 감사 기록: 조회 1 + 실제 보정 2(같은 동작 재전송은 기록 안 함). 대상은 회원, IP 포함
        assertThat(jdbcTemplate.queryForList("""
                SELECT action FROM admin_audit_log
                WHERE admin_account_id = ? AND target_type = 'MEMBER' AND target_id = ? AND ip_address = ?
                ORDER BY id
                """, String.class, principal.adminId(), member, IP))
                .containsExactly("VISIT_CERTIFICATION_VIEWED", "VISIT_CERTIFICATION_OVERRIDDEN",
                        "VISIT_CERTIFICATION_OVERRIDDEN");

        // 해제 뒤에는 참여 기록으로 판정: 참여 전에 쓴 리뷰만 작성 당시 미인증
        assertThat(service.badgeFor(apartment, member, ENDED.plusSeconds(60)))
                .isEqualTo(new VisitCertificationBadge(true, true));
        assertThat(service.badgeFor(apartment, member, ENDED.minusSeconds(60)))
                .isEqualTo(new VisitCertificationBadge(false, true));
    }

    @Test
    void 두_관리자가_동시에_같은_보정을_보내도_이력은_한_행이다() throws Exception {
        long apartment = apartment();
        long member = member();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<AdminVisitCertificationResponse>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return override(member, apartment, VisitCertificationAction.GRANT, "동시 인정");
                }));
            }
            start.countDown();
            long changed = 0;
            for (java.util.concurrent.Future<AdminVisitCertificationResponse> result : results) {
                if (result.get(30, java.util.concurrent.TimeUnit.SECONDS).changed()) {
                    changed++;
                }
            }
            assertThat(changed).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM apartment_visit_certification_override WHERE member_id = ?", Integer.class, member))
                .isEqualTo(1);
    }

    @Test
    void 참여하지_않은_회원도_사유를_남겨_인정할_수_있다_GPS_오차() {
        long apartment = apartment();
        long member = member();

        AdminVisitCertificationResponse granted =
                override(member, apartment, VisitCertificationAction.GRANT, "GPS 오차, 스터디장 확인");

        assertThat(granted.certified()).isTrue();
        assertThat(granted.source()).isEqualTo(Source.ADMIN_GRANT);
        assertThat(granted.participated()).isFalse();
        assertThat(service.badgeFor(apartment, member, NOW)).isEqualTo(new VisitCertificationBadge(true, true));
    }

    @Test
    void 보정이_없을_때의_해제와_사유_없는_요청과_없는_대상은_기록하지_않는다() {
        long apartment = apartment();
        long member = member();

        assertThat(override(member, apartment, VisitCertificationAction.CLEAR, "확인").overrides()).isEmpty();
        assertThatThrownBy(() -> override(member, apartment, VisitCertificationAction.GRANT, "   "))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE));
        assertThatThrownBy(() -> override(Long.MAX_VALUE, apartment, VisitCertificationAction.GRANT, "확인"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.MEMBER_NOT_FOUND));
        assertThatThrownBy(() -> override(member, Long.MAX_VALUE, VisitCertificationAction.GRANT, "확인"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_NOT_FOUND));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM apartment_visit_certification_override WHERE member_id = ?", Integer.class, member))
                .isZero();
    }

    @Test
    void 탈퇴한_회원에게는_새_보정을_남기지_않지만_조회는_된다() {
        long apartment = apartment();
        long member = member();
        jdbcTemplate.update("UPDATE member SET status = 'DELETED', deleted_at = now() WHERE id = ?", member);

        assertThatThrownBy(() -> override(member, apartment, VisitCertificationAction.GRANT, "확인"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.MEMBER_NOT_FOUND));
        assertThat(admin.view(principal, IP, member, apartment).overrides()).isEmpty();
    }

    @Test
    void 스키마가_잘못된_동작과_빈_사유를_막는다() {
        long apartment = apartment();
        long member = member();

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO apartment_visit_certification_override
                    (member_id, apartment_id, action, reason, admin_account_id, admin_login_id)
                VALUES (?, ?, 'DELETE', '사유', ?, 'x')
                """, member, apartment, principal.adminId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO apartment_visit_certification_override
                    (member_id, apartment_id, action, reason, admin_account_id, admin_login_id)
                VALUES (?, ?, 'GRANT', '  ', ?, 'x')
                """, member, apartment, principal.adminId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 단지_병합_때_보정_이력이_대표_아파트로_옮겨지고_인증이_유지된다() {
        long representative = apartment();
        long absorbed = apartment();
        long member = member();
        override(member, absorbed, VisitCertificationAction.GRANT, "병합 전 인정");

        ApartmentReferenceMover mover = new ApartmentReferenceMover(jdbcTemplate);
        ApartmentReferenceMover.MoveCounts moved =
                tx.execute(status -> mover.move(representative, List.of(absorbed)));

        assertThat(moved.moves()).containsEntry("apartment_visit_certification_override", 1);
        assertThat(service.badgeFor(representative, member, NOW)).isEqualTo(new VisitCertificationBadge(true, true));
        assertThat(admin.view(principal, IP, member, representative).overrides()).hasSize(1);
    }

    private AdminVisitCertificationResponse override(
            long member,
            long apartment,
            VisitCertificationAction action,
            String reason
    ) {
        return tx.execute(status -> admin.override(principal, IP,
                new AdminVisitCertificationOverrideRequest(member, apartment, action, reason)));
    }

    private long apartment() {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude
                ) VALUES (?, '인증단지', '서울특별시 인증로 1', '11500', '테스트구', '테스트동', '1150010300', 126.85, 37.55)
                RETURNING id
                """, Long.class, "T215C-" + UUID.randomUUID());
    }

    private long member() {
        return jdbcTemplate.queryForObject(
                "INSERT INTO member (email, nickname) VALUES (?, ?) RETURNING id", Long.class,
                "t215c-" + UUID.randomUUID() + "@test.local", "t215c-" + UUID.randomUUID().toString().substring(0, 8));
    }

    private long study(long apartment, long leader) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, 'goal', 5) RETURNING id",
                Long.class, apartment, leader);
    }

    private long session(long study) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at, ended_at, end_reason)
                VALUES (?, 'ENDED', ?, ?, 'ALL_ENDED')
                RETURNING id
                """, Long.class, study, Timestamp.from(ENDED.minusSeconds(3600)), Timestamp.from(ENDED));
    }

    private void participate(long session, long member, String status, Instant endedAt) {
        jdbcTemplate.update("""
                INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at, end_reason, stay_duration_sec)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, session, member, status, Timestamp.from(ENDED.minusSeconds(3600)),
                endedAt == null ? null : Timestamp.from(endedAt),
                endedAt == null ? null : "SELF", endedAt == null ? null : 3600);
    }
}
