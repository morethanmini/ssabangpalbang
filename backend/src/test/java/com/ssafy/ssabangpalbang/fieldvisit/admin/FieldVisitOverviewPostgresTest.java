package com.ssafy.ssabangpalbang.fieldvisit.admin;

import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Item;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Marker;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.State;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MENTOR-11 — 관리자 임장 현황 집계를 실제 PostgreSQL에서 검증한다. 시각은 고정(2026-10-27 14:00 KST).
 * 시나리오(오늘): S1 종료·S2 예정(시작 시각 지남)·S3 예정·S10 예정(자정 경계) 은 단지 A1,
 * S4 진행 중(참여 2명)·S5 취소·S7 어제 시작해 진행 중 은 좌표 없는 단지 A2.
 * 제외: S6 삭제된 스터디, S8 내일 00:00 KST 일정, S9 어제 완료 일정.
 */
@Tag("postgres")
@DataJpaTest
@Import({FieldVisitOverviewService.class, FieldVisitOverviewPostgresTest.FixedClock.class})
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FieldVisitOverviewPostgresTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-10-27T05:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false)
                .withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        return new PostgreSQLContainer<>(
                DockerImageName.parse(image.get()).asCompatibleSubstituteFor("postgres"))
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 27);

    @Autowired
    FieldVisitOverviewService service;
    @Autowired
    JdbcClient jdbc;

    long a1;
    long a2;
    long[] members = new long[3];
    Map<String, Long> studies = new java.util.HashMap<>();
    long s2Session;

    @BeforeEach
    void seed() {
        clean();
        a1 = apartment("A1", "37.5400000", "127.0200000");
        a2 = apartment("A2", "0", "0");
        for (int i = 0; i < members.length; i++) {
            members[i] = member(i);
        }
        // 오늘(KST 10-27) 종료: 일정 10:00 완료, 세션 10:05~12:00
        study("S1", a1, null, "COMPLETED", "2026-10-27T10:00:00+09:00", "COMPLETED");
        session("S1", "ENDED", "2026-10-27T10:05:00+09:00", "2026-10-27T12:00:00+09:00");
        // 예정이지만 13:00 시작 시각이 지남, 세션 없음
        study("S2", a1, null, "CLOSED", "2026-10-27T13:00:00+09:00", "SCHEDULED");
        // 예정(15:00)
        study("S3", a1, null, "CLOSED", "2026-10-27T15:00:00+09:00", "SCHEDULED");
        // 진행 중, 참여 2명(진행)·1명(종료)
        study("S4", a2, null, "IN_PROGRESS", "2026-10-27T09:00:00+09:00", "SCHEDULED");
        long s4 = session("S4", "IN_PROGRESS", "2026-10-27T09:10:00+09:00", null);
        participant(s4, members[0], "IN_PROGRESS");
        participant(s4, members[1], "IN_PROGRESS");
        participant(s4, members[2], "ENDED");
        // 취소
        study("S5", a2, null, "CANCELED", "2026-10-27T11:00:00+09:00", "CANCELED");
        // 삭제된 스터디(오늘 일정)
        study("S6", a1, "2026-10-27T08:00:00+09:00", "CLOSED", "2026-10-27T11:30:00+09:00", "SCHEDULED");
        // 어제 23:30 시작해 자정을 넘겨 진행 중
        study("S7", a2, null, "IN_PROGRESS", "2026-10-26T23:00:00+09:00", "SCHEDULED");
        session("S7", "IN_PROGRESS", "2026-10-26T23:30:00+09:00", null);
        // 내일 00:00 KST 일정(오늘 제외) — 내일 조회에서만 보인다
        study("S8", a1, null, "CLOSED", "2026-10-28T00:00:00+09:00", "SCHEDULED");
        // 어제 완료 일정(세션 없음) — 제외
        study("S9", a1, null, "COMPLETED", "2026-10-26T10:00:00+09:00", "COMPLETED");
        // 오늘 00:00 KST 일정 — 오늘 포함(경계)
        study("S10", a1, null, "CLOSED", "2026-10-27T00:00:00+09:00", "SCHEDULED");
    }

    private void clean() {
        for (String table : List.of("field_participant", "field_session", "schedule", "study_member", "study")) {
            jdbc.sql("DELETE FROM " + table).update();
        }
        jdbc.sql("DELETE FROM apartment").update();
        jdbc.sql("DELETE FROM member").update();
    }

    private long apartment(String name, String lat, String lng) {
        return jdbc.sql("""
                        INSERT INTO apartment (complex_code, name, district_name, latitude, longitude)
                        VALUES (:code, :name, '성동구', CAST(:lat AS double precision), CAST(:lng AS double precision))
                        RETURNING id""")
                .param("code", "code-" + name).param("name", name).param("lat", lat).param("lng", lng)
                .query(Long.class).single();
    }

    private long member(int index) {
        return jdbc.sql("INSERT INTO member (email, nickname) VALUES (:email, :nick) RETURNING id")
                .param("email", "m" + index + "@test.kr").param("nick", "닉" + index)
                .query(Long.class).single();
    }

    private void study(String key, long apartmentId, String deletedAt, String studyStatus,
                       String startAt, String scheduleStatus) {
        long id = jdbc.sql("""
                        INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status, deleted_at)
                        VALUES (:apt, :leader, :title, '목표', 5, :status, CAST(:deleted AS timestamptz))
                        RETURNING id""")
                .param("apt", apartmentId).param("leader", members[0]).param("title", key + " 임장")
                .param("status", studyStatus).param("deleted", deletedAt)
                .query(Long.class).single();
        studies.put(key, id);
        jdbc.sql("""
                        INSERT INTO schedule (study_id, start_at, status)
                        VALUES (:study, CAST(:start AS timestamptz), :status)""")
                .param("study", id).param("start", startAt).param("status", scheduleStatus).update();
    }

    private long session(String key, String status, String startedAt, String endedAt) {
        return jdbc.sql("""
                        INSERT INTO field_session (study_id, status, started_at, ended_at)
                        VALUES (:study, :status, CAST(:started AS timestamptz), CAST(:ended AS timestamptz))
                        RETURNING id""")
                .param("study", studies.get(key)).param("status", status)
                .param("started", startedAt).param("ended", endedAt)
                .query(Long.class).single();
    }

    private void participant(long sessionId, long memberId, String status) {
        jdbc.sql("INSERT INTO field_participant (session_id, member_id, status) VALUES (:s, :m, :st)")
                .param("s", sessionId).param("m", memberId).param("st", status).update();
    }

    private Map<String, Item> byTitle(FieldVisitOverviewResponse response) {
        return response.items().stream().collect(Collectors.toMap(Item::studyTitle, Function.identity()));
    }

    @Test
    void 오늘_집계는_상태별_건수와_제외_규칙을_따른다() {
        FieldVisitOverviewResponse r = service.overview(null);

        assertThat(r.date()).isEqualTo(TODAY);
        assertThat(r.counts().scheduled()).isEqualTo(3);
        assertThat(r.counts().inProgress()).isEqualTo(2);
        assertThat(r.counts().ended()).isEqualTo(1);
        assertThat(r.counts().canceled()).isEqualTo(1);
        assertThat(r.items()).extracting(Item::studyTitle)
                .containsExactlyInAnyOrder("S1 임장", "S2 임장", "S3 임장", "S4 임장", "S5 임장", "S7 임장", "S10 임장");
        // 삭제된 스터디·내일 일정·어제 완료 일정은 없다
        assertThat(r.items()).extracting(Item::studyTitle).doesNotContain("S6 임장", "S8 임장", "S9 임장");
    }

    @Test
    void 항목은_상태와_지연_참여_인원을_정확히_돌려주고_개인_정보는_없다() {
        Map<String, Item> items = byTitle(service.overview(TODAY));

        assertThat(items.get("S1 임장").state()).isEqualTo(State.ENDED);
        assertThat(items.get("S1 임장").sessionEndedAt()).isNotNull();
        assertThat(items.get("S2 임장").state()).isEqualTo(State.SCHEDULED);
        assertThat(items.get("S2 임장").startOverdue()).isTrue();
        assertThat(items.get("S3 임장").startOverdue()).isFalse();
        assertThat(items.get("S4 임장").state()).isEqualTo(State.IN_PROGRESS);
        assertThat(items.get("S4 임장").activeParticipantCount()).isEqualTo(2);
        assertThat(items.get("S5 임장").state()).isEqualTo(State.CANCELED);
        // 자정을 넘겨 진행 중인 임장은 오늘 조회에 포함된다
        assertThat(items.get("S7 임장").state()).isEqualTo(State.IN_PROGRESS);
        // KST 00:00 일정은 그날에 속한다
        assertThat(items.get("S10 임장").state()).isEqualTo(State.SCHEDULED);
        assertThat(FieldVisitOverviewResponse.Item.class.getRecordComponents())
                .extracting(c -> c.getName()).noneMatch(n -> n.toLowerCase().contains("member")
                        || n.toLowerCase().contains("leader") || n.toLowerCase().contains("phone"));
    }

    @Test
    void 동일_단지_복수_스터디는_한_마커로_합치고_좌표_불명은_숨긴다() {
        List<Marker> markers = service.overview(TODAY).markers();

        assertThat(markers).hasSize(2);
        Marker m1 = markers.stream().filter(m -> m.apartmentId() == a1).findFirst().orElseThrow();
        assertThat(m1.coordinateAvailable()).isTrue();
        assertThat(m1.latitude()).isEqualTo(37.54);
        assertThat(m1.longitude()).isEqualTo(127.02);
        assertThat(m1.counts().ended()).isEqualTo(1);
        assertThat(m1.counts().scheduled()).isEqualTo(3);
        Marker m2 = markers.stream().filter(m -> m.apartmentId() == a2).findFirst().orElseThrow();
        assertThat(m2.coordinateAvailable()).isFalse();
        assertThat(m2.latitude()).isNull();
        assertThat(m2.longitude()).isNull();
        assertThat(m2.counts().inProgress()).isEqualTo(2);
        assertThat(m2.counts().canceled()).isEqualTo(1);
    }

    @Test
    void 내일을_조회하면_내일_00시_일정만_보이고_지난_진행_중_세션은_섞이지_않는다() {
        FieldVisitOverviewResponse r = service.overview(TODAY.plusDays(1));

        assertThat(r.items()).extracting(Item::studyTitle).containsExactly("S8 임장");
        assertThat(r.items().get(0).state()).isEqualTo(State.SCHEDULED);
        assertThat(r.items().get(0).startOverdue()).isFalse();
        assertThat(r.counts().scheduled()).isEqualTo(1);
        assertThat(r.counts().inProgress()).isZero();
    }

    @Test
    void 새로고침하면_세션_시작과_종료가_집계에_바로_반영된다() {
        // S2가 늦게 시작 → 진행 중, S4가 종료 → 종료
        s2Session = session("S2", "IN_PROGRESS", "2026-10-27T13:40:00+09:00", null);
        participant(s2Session, members[0], "IN_PROGRESS");
        jdbc.sql("UPDATE field_session SET status = 'ENDED', ended_at = CAST(:at AS timestamptz) "
                        + "WHERE study_id = :study")
                .param("at", "2026-10-27T13:50:00+09:00").param("study", studies.get("S4")).update();

        FieldVisitOverviewResponse r = service.overview(TODAY);
        Map<String, Item> items = byTitle(r);

        assertThat(items.get("S2 임장").state()).isEqualTo(State.IN_PROGRESS);
        assertThat(items.get("S2 임장").activeParticipantCount()).isEqualTo(1);
        assertThat(items.get("S2 임장").startOverdue()).isFalse();
        assertThat(items.get("S4 임장").state()).isEqualTo(State.ENDED);
        assertThat(items.get("S4 임장").activeParticipantCount()).isZero();
        assertThat(r.counts().scheduled()).isEqualTo(2);
        assertThat(r.counts().inProgress()).isEqualTo(2);
        assertThat(r.counts().ended()).isEqualTo(2);
    }

    @Test
    void 일정이_없고_세션만_있어도_세션_시작일에_보인다() {
        jdbc.sql("DELETE FROM schedule WHERE study_id = :study").param("study", studies.get("S4")).update();

        Map<String, Item> items = byTitle(service.overview(TODAY));

        assertThat(items.get("S4 임장").state()).isEqualTo(State.IN_PROGRESS);
        assertThat(items.get("S4 임장").scheduledStartAt()).isNull();
    }

    @Test
    void 아무것도_없는_날은_빈_목록과_0건이다() {
        FieldVisitOverviewResponse r = service.overview(LocalDate.of(2026, 12, 25));

        assertThat(r.items()).isEmpty();
        assertThat(r.markers()).isEmpty();
        assertThat(r.counts().scheduled() + r.counts().inProgress() + r.counts().ended() + r.counts().canceled())
                .isZero();
    }
}
