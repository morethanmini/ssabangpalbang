package com.ssafy.ssabangpalbang.home.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-259 홈 임장 영역의 진행 중·종료 구분 조회를 실제 PostgreSQL에서 확인한다.
 * 기준일은 2030-01-02 0시(Asia/Seoul = 2030-01-01T15:00Z)이고 값은 모두 가짜다.
 */
@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class HomeVisitStatusPostgresTest {

    private static final Instant START_OF_TODAY = Instant.parse("2030-01-01T15:00:00Z");
    private static final Instant TODAY_VISIT = Instant.parse("2030-01-02T01:00:00Z");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId).asCompatibleSubstituteFor("postgres")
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
    }

    @Autowired
    private HomeQueryRepository homeQueryRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long memberId;
    private Long apartmentId;
    private String suffix;

    @BeforeEach
    void setUp() {
        suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        memberId = insertMember(suffix);
        apartmentId = insertApartment(suffix);
    }

    @Test
    void 시작_전_임장은_세션_상태가_없다() {
        Long studyId = studyWithSchedule("CLOSED", TODAY_VISIT);

        assertThat(nextVisits()).singleElement().satisfies(row -> {
            assertThat(row.getStudyId()).isEqualTo(studyId);
            assertThat(row.getFieldSessionStatus()).isNull();
        });
        assertThat(endedVisits()).isEmpty();
    }

    @Test
    void 세션이_진행_중이고_본인이_참여_중이면_진행_중으로_보인다() {
        Long studyId = studyWithSchedule("IN_PROGRESS", TODAY_VISIT);
        Long sessionId = insertSession(studyId, "IN_PROGRESS", null);
        insertParticipant(sessionId, memberId, "IN_PROGRESS", null);

        assertThat(nextVisits()).singleElement().satisfies(row -> {
            assertThat(row.getStudyId()).isEqualTo(studyId);
            assertThat(row.getFieldSessionStatus()).isEqualTo("IN_PROGRESS");
        });
        assertThat(endedVisits()).isEmpty();
    }

    @Test
    void 세션이_진행_중이고_본인이_아직_합류하지_않아도_진행_중으로_보인다() {
        Long studyId = studyWithSchedule("IN_PROGRESS", TODAY_VISIT);
        insertSession(studyId, "IN_PROGRESS", null);

        assertThat(nextVisits()).singleElement().satisfies(row ->
                assertThat(row.getFieldSessionStatus()).isEqualTo("IN_PROGRESS")
        );
    }

    @Test
    void 본인이_먼저_마치면_다음_임장에서_빠지고_오늘_마친_임장으로_보인다() {
        Long studyId = studyWithSchedule("IN_PROGRESS", TODAY_VISIT);
        Long sessionId = insertSession(studyId, "IN_PROGRESS", null);
        Instant myEnd = Instant.parse("2030-01-02T03:00:00Z");
        insertParticipant(sessionId, memberId, "ENDED", myEnd);

        assertThat(nextVisits()).isEmpty();
        assertThat(endedVisits()).singleElement().satisfies(row -> {
            assertThat(row.getStudyId()).isEqualTo(studyId);
            assertThat(row.getApartmentName()).startsWith("홈아파트");
            assertThat(row.getEndedAt()).isEqualTo(myEnd);
        });
    }

    @Test
    void 세션이_오늘_종료되면_참여자_상태와_무관하게_오늘_마친_임장으로_보인다() {
        Long studyId = studyWithSchedule("IN_PROGRESS", TODAY_VISIT);
        Instant sessionEnd = Instant.parse("2030-01-02T04:00:00Z");
        Long sessionId = insertSession(studyId, "ENDED", sessionEnd);
        insertParticipant(sessionId, memberId, "IN_PROGRESS", null);

        assertThat(nextVisits()).isEmpty();
        assertThat(endedVisits()).singleElement().satisfies(row -> {
            assertThat(row.getStudyId()).isEqualTo(studyId);
            assertThat(row.getEndedAt()).isEqualTo(sessionEnd);
        });
    }

    @Test
    void 어제_마친_임장은_오늘_마친_임장이_아니다() {
        Long studyId = studyWithSchedule("IN_PROGRESS", Instant.parse("2030-01-01T01:00:00Z"));
        Instant yesterdayEnd = Instant.parse("2030-01-01T14:59:59Z");
        Long sessionId = insertSession(studyId, "ENDED", yesterdayEnd);
        insertParticipant(sessionId, memberId, "ENDED", yesterdayEnd);

        assertThat(endedVisits()).isEmpty();
    }

    @Test
    void 참여하지_않은_세션의_종료는_내_임장으로_보이지_않는다() {
        Long studyId = studyWithSchedule("IN_PROGRESS", TODAY_VISIT);
        Long sessionId = insertSession(studyId, "ENDED", Instant.parse("2030-01-02T04:00:00Z"));
        Long otherMemberId = insertMember(suffix + "o");
        insertParticipant(sessionId, otherMemberId, "ENDED", Instant.parse("2030-01-02T04:00:00Z"));

        assertThat(endedVisits()).isEmpty();
    }

    @Test
    void 오늘_임장을_마쳐도_나중_임장이_있으면_다음_임장으로_보인다() {
        Long endedStudyId = studyWithSchedule("IN_PROGRESS", TODAY_VISIT);
        Long sessionId = insertSession(endedStudyId, "IN_PROGRESS", null);
        insertParticipant(sessionId, memberId, "ENDED", Instant.parse("2030-01-02T03:00:00Z"));
        Long laterStudyId = studyWithSchedule("CLOSED", Instant.parse("2030-01-05T01:00:00Z"));

        assertThat(nextVisits()).singleElement().satisfies(row -> {
            assertThat(row.getStudyId()).isEqualTo(laterStudyId);
            assertThat(row.getFieldSessionStatus()).isNull();
        });
        assertThat(endedVisits()).singleElement().satisfies(row ->
                assertThat(row.getStudyId()).isEqualTo(endedStudyId)
        );
    }

    @Test
    void 다른_회원의_종료는_내_다음_임장을_가리지_않는다() {
        Long studyId = studyWithSchedule("IN_PROGRESS", TODAY_VISIT);
        Long sessionId = insertSession(studyId, "IN_PROGRESS", null);
        Long otherMemberId = insertMember(suffix + "p");
        insertParticipant(sessionId, otherMemberId, "ENDED", Instant.parse("2030-01-02T03:00:00Z"));
        insertParticipant(sessionId, memberId, "IN_PROGRESS", null);

        assertThat(nextVisits()).singleElement().satisfies(row -> {
            assertThat(row.getStudyId()).isEqualTo(studyId);
            assertThat(row.getFieldSessionStatus()).isEqualTo("IN_PROGRESS");
        });
    }

    private List<HomeNextVisitRow> nextVisits() {
        return homeQueryRepository.findNextVisit(memberId, START_OF_TODAY, PageRequest.of(0, 1));
    }

    private List<HomeEndedVisitRow> endedVisits() {
        return homeQueryRepository.findTodayEndedVisit(memberId, START_OF_TODAY, PageRequest.of(0, 1));
    }

    private Long studyWithSchedule(String studyStatus, Instant startAt) {
        Long studyId = jdbcTemplate.queryForObject(
                """
                        INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                        VALUES (?, ?, ?, '홈 검증', 4, ?)
                        RETURNING id
                        """,
                Long.class,
                apartmentId,
                memberId,
                "홈 임장 " + UUID.randomUUID(),
                studyStatus
        );
        jdbcTemplate.update(
                """
                        INSERT INTO study_member (study_id, member_id, role, status)
                        VALUES (?, ?, 'LEADER', 'ACTIVE')
                        """,
                studyId,
                memberId
        );
        jdbcTemplate.update(
                """
                        INSERT INTO schedule (study_id, start_at, end_at, meeting_place, status)
                        VALUES (?, ?, ?, '시청역 1번 출구', 'SCHEDULED')
                        """,
                studyId,
                Timestamp.from(startAt),
                Timestamp.from(startAt.plus(3, ChronoUnit.HOURS))
        );
        return studyId;
    }

    private Long insertSession(Long studyId, String status, Instant endedAt) {
        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO field_session (study_id, status, started_at, ended_at)
                        VALUES (?, ?, ?, ?)
                        RETURNING id
                        """,
                Long.class,
                studyId,
                status,
                Timestamp.from(TODAY_VISIT),
                endedAt == null ? null : Timestamp.from(endedAt)
        );
    }

    private void insertParticipant(Long sessionId, Long participantId, String status, Instant endedAt) {
        jdbcTemplate.update(
                """
                        INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                sessionId,
                participantId,
                status,
                Timestamp.from(TODAY_VISIT),
                endedAt == null ? null : Timestamp.from(endedAt)
        );
    }

    private Long insertMember(String value) {
        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO member (email, password_hash, nickname, status)
                        VALUES (?, 'encoded-password', ?, 'ACTIVE')
                        RETURNING id
                        """,
                Long.class,
                "home-" + value + "@example.com",
                "홈회원" + value
        );
    }

    private Long insertApartment(String value) {
        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO apartment (complex_code, name, address, district_name, longitude, latitude)
                        VALUES (?, ?, '서울 중구 테스트로 1', '중구', 126.9780, 37.5665)
                        RETURNING id
                        """,
                Long.class,
                "home-" + value,
                "홈아파트" + value
        );
    }
}
