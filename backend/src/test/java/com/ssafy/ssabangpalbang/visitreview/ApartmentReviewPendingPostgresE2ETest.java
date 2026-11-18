package com.ssafy.ssabangpalbang.visitreview;

import com.ssafy.ssabangpalbang.fieldvisit.dto.request.FieldVisitCloseRequestBody;
import com.ssafy.ssabangpalbang.fieldvisit.dto.request.FieldVisitFinishCancelRequestBody;
import com.ssafy.ssabangpalbang.fieldvisit.dto.request.FieldVisitFinishRequestBody;
import com.ssafy.ssabangpalbang.fieldvisit.integration.ReportRequestPort;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitCloseService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitCloseVoteService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitFinishCancelService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitFinishService;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttAudioDeletionPort;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttDispatchPort;
import com.ssafy.ssabangpalbang.media.service.GatewayMediaAccessUrlProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

/**
 * BE-073 1단계 — 임장 종료 직후 리뷰 작성 대기를 실제 PostgreSQL과 실제 종료 서비스로 검증한다.
 * 정상(자기 종료·스터디장 마감·과반수 종료), 중복 요청·동시성, 종료 취소·재종료, 완료 보존, 사용자 격리,
 * 기록 실패가 종료를 막지 않음, 회원 삭제 시 정리, 제약 위반을 다룬다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class ApartmentReviewPendingPostgresE2ETest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        return new PostgreSQLContainer<>(
                DockerImageName.parse(image.get()).asCompatibleSubstituteFor("postgres")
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
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @Autowired
    private FieldVisitFinishService finishService;
    @Autowired
    private FieldVisitFinishCancelService cancelService;
    @Autowired
    private FieldVisitCloseService closeService;
    @Autowired
    private FieldVisitCloseVoteService closeVoteService;
    @Autowired
    private ApartmentReviewPendingService pendingService;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private ReportRequestPort reportRequestPort;
    @MockitoBean
    private SttDispatchPort sttDispatchPort;
    @MockitoBean
    private SttAudioDeletionPort sttAudioDeletionPort;
    @MockitoBean
    private GatewayMediaAccessUrlProvider mediaAccessUrlProvider;

    private Long apartmentId;
    private Long studyId;
    private Long sessionId;
    private Long leaderId;
    private List<Long> memberIds;

    @BeforeEach
    void setUp() {
        cleanup();
        when(mediaAccessUrlProvider.issueAll(anyCollection())).thenReturn(java.util.Map.of());
    }

    @AfterEach
    void tearDown() {
        jdbc.execute("DROP TRIGGER IF EXISTS trg_fail_pending ON apartment_review_pending");
        jdbc.execute("DROP FUNCTION IF EXISTS fail_pending()");
        cleanup();
    }

    @Test
    void 본인_종료는_작성_대기를_만들고_목록에서_복구된다() {
        seed(2);
        Long member = memberIds.get(1);

        finish(member);

        List<java.util.Map<String, Object>> rows = pendingRows(member);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("status", "PENDING")
                .containsEntry("apartment_id", apartmentId)
                .containsEntry("study_id", studyId)
                .containsEntry("field_session_id", sessionId);
        var listed = pendingService.listPending(member);
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).apartmentName()).isEqualTo("REVPEND-APT");
        assertThat(listed.get(0).apartmentId()).isEqualTo(apartmentId);
        // 참여 종료 자체는 유지된다(리뷰와 무관).
        assertThat(participantStatus(member)).isEqualTo("ENDED");
    }

    @Test
    void 같은_종료_요청을_반복해도_대기는_한_건이다() {
        seed(2);
        Long member = memberIds.get(1);

        finish(member);
        finish(member);
        finish(member);

        assertThat(pendingRows(member)).hasSize(1);
    }

    @Test
    void 이미_종료된_참여자는_재요청에서_누락된_대기가_복구된다() {
        seed(2);
        Long member = memberIds.get(1);
        jdbc.update("""
                UPDATE field_participant SET status = 'ENDED', ended_at = ?, end_reason = 'SELF_ENDED',
                    stay_duration_sec = 100 WHERE session_id = ? AND member_id = ?""",
                Timestamp.from(Instant.now().minusSeconds(60)), sessionId, member);
        assertThat(pendingRows(member)).isEmpty();

        finish(member);

        assertThat(pendingRows(member)).hasSize(1);
    }

    @Test
    void 마지막_참여자가_종료하면_세션이_끝나고_모든_참여자의_대기가_있다() {
        seed(2);

        finish(memberIds.get(0));
        finish(memberIds.get(1));

        assertThat(jdbc.queryForObject("SELECT status FROM field_session WHERE id = ?", String.class, sessionId))
                .isEqualTo("ENDED");
        assertThat(count("SELECT COUNT(*) FROM report WHERE study_id = ?", studyId)).isEqualTo(1);
        assertThat(pendingRows(memberIds.get(0))).hasSize(1);
        assertThat(pendingRows(memberIds.get(1))).hasSize(1);
    }

    @Test
    void 스터디장_마감은_강제_종료된_참여자에게도_대기를_만든다() {
        seed(3);
        finish(memberIds.get(1));

        closeService.close(studyId, leaderId, new FieldVisitCloseRequestBody(true, UUID.randomUUID().toString()));

        assertThat(count("SELECT COUNT(*) FROM apartment_review_pending WHERE field_session_id = ?", sessionId))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT status FROM field_session WHERE id = ?", String.class, sessionId))
                .isEqualTo("ENDED");
    }

    @Test
    void 과반수_종료는_강제_종료된_참여자에게도_대기를_만든다() {
        seed(3);

        closeVoteService.vote(studyId, memberIds.get(0));
        closeVoteService.vote(studyId, memberIds.get(1));

        assertThat(count("SELECT COUNT(*) FROM apartment_review_pending WHERE field_session_id = ?", sessionId))
                .isEqualTo(3);
    }

    @Test
    void 종료를_취소하면_대기가_무효가_되고_다시_종료하면_되살아난다() {
        seed(2);
        Long member = memberIds.get(1);
        finish(member);

        cancelService.cancel(studyId, member, new FieldVisitFinishCancelRequestBody(UUID.randomUUID().toString()));

        assertThat(pendingRows(member)).hasSize(1);
        assertThat(pendingRows(member).get(0)).containsEntry("status", "VOIDED");
        assertThat(pendingService.listPending(member)).isEmpty();

        finish(member);

        assertThat(pendingRows(member)).hasSize(1);
        assertThat(pendingRows(member).get(0)).containsEntry("status", "PENDING");
        assertThat(pendingService.listPending(member)).hasSize(1);
    }

    @Test
    void 완료된_대기는_다시_종료해도_되살아나지_않고_완료는_멱등이다() {
        seed(2);
        Long member = memberIds.get(1);
        finish(member);

        assertThat(pendingService.complete(member, apartmentId, 9001L, Instant.now())).isEqualTo(1);
        assertThat(pendingService.complete(member, apartmentId, 9001L, Instant.now())).isZero();
        finish(member);

        var row = pendingRows(member).get(0);
        assertThat(row).containsEntry("status", "COMPLETED").containsEntry("review_id", 9001L);
        assertThat(pendingService.listPending(member)).isEmpty();
        // 대기가 없는 회원(독립 방문 리뷰)에게 완료를 알려도 아무 일도 없다.
        assertThat(pendingService.complete(memberIds.get(0), apartmentId, 9002L, Instant.now())).isZero();
    }

    @Test
    void 대기_목록은_본인_것만_보인다() {
        seed(3);
        finish(memberIds.get(1));
        finish(memberIds.get(2));

        assertThat(pendingService.listPending(memberIds.get(1))).hasSize(1);
        assertThat(pendingService.listPending(memberIds.get(2))).hasSize(1);
        assertThat(pendingService.listPending(memberIds.get(0))).isEmpty();
        assertThat(pendingService.listPending(-1L)).isEmpty();
    }

    @Test
    void 같은_참여자의_동시_기록은_한_건으로_수렴한다() throws Exception {
        seed(2);
        Long member = memberIds.get(1);
        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return pendingService.markPending(member, apartmentId, studyId, sessionId, Instant.now());
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int inserted = 0;
            for (Future<Integer> future : futures) {
                inserted += future.get(30, TimeUnit.SECONDS);
            }
            assertThat(inserted).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(pendingRows(member)).hasSize(1);
    }

    @Test
    void 같은_사용자의_동시_종료_요청도_세션_종료와_대기는_한_번이다() throws Exception {
        seed(2);
        Long member = memberIds.get(1);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    finish(member);
                    return null;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(pendingRows(member)).hasSize(1);
    }

    @Test
    void 대기_기록이_실패해도_임장_종료와_리포트_생성은_성공한다() {
        seed(1);
        jdbc.execute("""
                CREATE FUNCTION fail_pending() RETURNS trigger LANGUAGE plpgsql AS
                $$ BEGIN RAISE EXCEPTION 'forced pending failure'; END $$""");
        jdbc.execute("""
                CREATE TRIGGER trg_fail_pending BEFORE INSERT ON apartment_review_pending
                FOR EACH ROW EXECUTE FUNCTION fail_pending()""");

        finish(memberIds.get(0));

        assertThat(participantStatus(memberIds.get(0))).isEqualTo("ENDED");
        assertThat(jdbc.queryForObject("SELECT status FROM field_session WHERE id = ?", String.class, sessionId))
                .isEqualTo("ENDED");
        assertThat(count("SELECT COUNT(*) FROM report WHERE study_id = ?", studyId)).isEqualTo(1);
        assertThat(pendingRows(memberIds.get(0))).isEmpty();
    }

    @Test
    void 회원이_삭제되면_대기도_함께_사라진다() {
        seed(2);
        Long member = memberIds.get(1);
        finish(member);
        assertThat(pendingRows(member)).hasSize(1);

        jdbc.update("DELETE FROM apartment_review_pending WHERE member_id = ?", leaderId);
        jdbc.update("DELETE FROM field_participant WHERE member_id = ?", member);
        jdbc.update("DELETE FROM study_member WHERE member_id = ?", member);
        jdbc.update("DELETE FROM member WHERE id = ?", member);

        assertThat(count("SELECT COUNT(*) FROM apartment_review_pending WHERE member_id = ?", member)).isZero();
    }

    @Test
    void 허용되지_않는_상태값과_중복_행은_DB가_거부한다() {
        seed(2);
        Long member = memberIds.get(1);
        finish(member);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE apartment_review_pending SET status = 'BOGUS' WHERE member_id = ?", member))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO apartment_review_pending
                    (member_id, apartment_id, study_id, field_session_id, status, ended_at)
                VALUES (?, ?, ?, ?, 'PENDING', now())""", member, apartmentId, studyId, sessionId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void finish(Long memberId) {
        finishService.finish(studyId, memberId,
                new FieldVisitFinishRequestBody(true, UUID.randomUUID().toString()));
    }

    private List<java.util.Map<String, Object>> pendingRows(Long memberId) {
        return jdbc.queryForList(
                "SELECT * FROM apartment_review_pending WHERE member_id = ? ORDER BY id", memberId);
    }

    private String participantStatus(Long memberId) {
        return jdbc.queryForObject(
                "SELECT status FROM field_participant WHERE session_id = ? AND member_id = ?",
                String.class, sessionId, memberId);
    }

    private long count(String sql, Object arg) {
        Long value = jdbc.queryForObject(sql, Long.class, arg);
        return value == null ? 0 : value;
    }

    private void seed(int participantCount) {
        apartmentId = jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, 'REVPEND-APT', 127.0, 37.5) RETURNING id""",
                Long.class, "REVPEND-" + UUID.randomUUID());
        memberIds = new ArrayList<>();
        for (int i = 0; i < participantCount; i++) {
            memberIds.add(insertMember("revpend-member-" + i));
        }
        leaderId = memberIds.get(0);
        studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'revpend-goal', 8, 'revpend-study', 'IN_PROGRESS') RETURNING id""",
                Long.class, apartmentId, leaderId);
        for (int i = 0; i < memberIds.size(); i++) {
            jdbc.update("""
                    INSERT INTO study_member (study_id, member_id, role, status)
                    VALUES (?, ?, ?, 'ACTIVE')""", studyId, memberIds.get(i), i == 0 ? "LEADER" : "MEMBER");
        }
        Instant startedAt = Instant.now().minusSeconds(3600);
        sessionId = jdbc.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at)
                VALUES (?, 'IN_PROGRESS', ?) RETURNING id""", Long.class, studyId, Timestamp.from(startedAt));
        for (Long memberId : memberIds) {
            jdbc.update("""
                    INSERT INTO field_participant (session_id, member_id, status, started_at)
                    VALUES (?, ?, 'IN_PROGRESS', ?)""", sessionId, memberId, Timestamp.from(startedAt));
        }
    }

    private Long insertMember(String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed)
                VALUES (?, ?, false, true, false) RETURNING id""",
                Long.class, prefix + "-" + suffix + "@test.local", prefix + suffix);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM apartment_review_pending");
        jdbc.update("DELETE FROM report");
        jdbc.update("DELETE FROM field_visit_close_vote");
        jdbc.update("DELETE FROM field_visit_start_request");
        jdbc.update("DELETE FROM field_record");
        jdbc.update("DELETE FROM checklist_answer");
        jdbc.update("DELETE FROM checklist_item");
        jdbc.update("DELETE FROM checklist");
        jdbc.update("DELETE FROM field_participant");
        jdbc.update("DELETE FROM field_visit_candidate");
        jdbc.update("DELETE FROM field_session");
        jdbc.update("DELETE FROM study_member WHERE study_id IN (SELECT id FROM study WHERE title = 'revpend-study')");
        jdbc.update("DELETE FROM study WHERE title = 'revpend-study'");
        jdbc.update("DELETE FROM apartment WHERE name = 'REVPEND-APT'");
        jdbc.update("DELETE FROM member WHERE email LIKE 'revpend-%@test.local'");
    }
}
