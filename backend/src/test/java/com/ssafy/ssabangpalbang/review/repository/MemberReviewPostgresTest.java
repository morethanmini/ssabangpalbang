package com.ssafy.ssabangpalbang.review.repository;

import com.ssafy.ssabangpalbang.review.domain.MemberReview;
import com.ssafy.ssabangpalbang.review.domain.MemberReviewStatus;
import com.ssafy.ssabangpalbang.review.repository.projection.MemberReviewTagCountRow;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class MemberReviewPostgresTest {

    private static final MemberReviewStatus PUBLISHED =
            MemberReviewStatus.PUBLISHED;
    private static final MigrationVersion V98 =
            MigrationVersion.fromVersion("98");
    private static final String MEMBER_INSERT = """
            INSERT INTO member (email, password_hash, nickname)
            VALUES (?, 'hash', ?)
            RETURNING id
            """;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test",
                false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId)
                        .asCompatibleSubstituteFor("postgres")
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
        registry.add(
                "spring.datasource.driver-class-name",
                () -> "org.postgresql.Driver"
        );
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add(
                "spring.kafka.bootstrap-servers",
                () -> "127.0.0.1:9092"
        );
    }

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired MemberReviewRepository memberReviewRepository;
    @Autowired MemberReviewTagRepository memberReviewTagRepository;

    private Long studyId;
    private Long reviewerId;
    private Long revieweeId;
    private Long hiddenReviewerId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM member_review_tag");
        jdbcTemplate.update("DELETE FROM member_review");
        jdbcTemplate.update("DELETE FROM study_member");
        jdbcTemplate.update("DELETE FROM study");
        jdbcTemplate.update("DELETE FROM apartment");
        jdbcTemplate.update("DELETE FROM member");

        reviewerId = insertMember("reviewer@example.com", "평가자");
        revieweeId = insertMember("reviewee@example.com", "평가대상");
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, longitude, latitude
                ) VALUES ('BE028', '테스트 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (
                    apartment_id, leader_id, title, goal, capacity, status
                ) VALUES (?, ?, '평가 테스트 스터디', '평가 검증', 4, 'COMPLETED')
                RETURNING id
                """, Long.class, apartmentId, reviewerId);
    }

    @Test
    void V32가_적용되고_태그_좋아요_평가를_저장한다() {
        Long reviewId = insertReview(reviewerId, revieweeId, true);
        insertTag(reviewId, "PUNCTUAL");

        Integer v32Applied = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM flyway_schema_history
                WHERE version = '32'
                  AND success = TRUE
                """, Integer.class);
        Integer storedTags = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_review_tag WHERE review_id = ?",
                Integer.class,
                reviewId
        );

        assertThat(v32Applied).isEqualTo(1);
        assertThat(storedTags).isEqualTo(1);
        assertThat(memberReviewRepository
                .countByRevieweeIdAndStatusAndLikedTrue(revieweeId, PUBLISHED))
                .isEqualTo(1L);
    }

    @Test
    void PostgreSQL이_중복_본인_평가와_별점_범위를_강제한다() {
        insertReview(reviewerId, revieweeId, true);

        assertThatThrownBy(() -> insertReview(reviewerId, revieweeId, false))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertReview(reviewerId, reviewerId, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertReviewWithRating(revieweeId, reviewerId, 6))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void PostgreSQL에서_평가수_좋아요수_태그_집계와_커서_정렬을_조회한다() {
        Long reviewer2 = insertMember("reviewer2@example.com", "평가자2");
        Long reviewer3 = insertMember("reviewer3@example.com", "평가자3");
        Instant newer = Instant.parse("2026-08-03T05:00:00Z");
        Instant older = Instant.parse("2026-08-02T05:00:00Z");

        Long olderId = insertReviewAt(reviewerId, revieweeId, false, older);
        Long newerLowerId = insertReviewAt(reviewer2, revieweeId, true, newer);
        Long newerHigherId = insertReviewAt(reviewer3, revieweeId, true, newer);
        insertTag(newerHigherId, "PUNCTUAL");
        insertTag(newerLowerId, "PUNCTUAL");
        insertTag(olderId, "THOROUGH");

        List<MemberReviewTagCountRow> tagCounts =
                memberReviewRepository.aggregateTagCountsByRevieweeIdAndStatus(
                        revieweeId,
                        PUBLISHED
                );
        List<MemberReview> firstPage =
                memberReviewRepository.findFirstPageByRevieweeIdAndStatus(
                        revieweeId,
                        PUBLISHED,
                        PageRequest.of(0, 2)
                );
        List<MemberReview> nextPage =
                memberReviewRepository.findNextPageByRevieweeIdAndStatus(
                        revieweeId,
                        PUBLISHED,
                        firstPage.get(1).getCreatedAt(),
                        firstPage.get(1).getId(),
                        PageRequest.of(0, 2)
                );

        assertThat(memberReviewRepository.countByRevieweeIdAndStatus(
                revieweeId,
                PUBLISHED
        )).isEqualTo(3L);
        assertThat(memberReviewRepository
                .countByRevieweeIdAndStatusAndLikedTrue(revieweeId, PUBLISHED))
                .isEqualTo(2L);
        assertThat(tagCounts).extracting(MemberReviewTagCountRow::getTagCode)
                .containsExactly("PUNCTUAL", "THOROUGH");
        assertThat(tagCounts.get(0).getTagCount()).isEqualTo(2L);
        assertThat(firstPage).extracting(MemberReview::getId)
                .containsExactly(newerHigherId, newerLowerId);
        assertThat(nextPage).extracting(MemberReview::getId)
                .containsExactly(olderId);
    }

    @Test
    void V98이_적용되면_기존_평가는_PUBLISHED이고_HIDDEN_외_상태는_거부한다() {
        String url = createDatabase();
        String previous = previousVersion(url);
        // 바로 아래 버전은 develop BE-042 V97(테스트 금융 원장)이다.
        assertThat(previous).isEqualTo("97");
        migrate(url, previous);
        JdbcTemplate db = jdbc(url);
        assertThat(db.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_name = 'member_review' AND column_name = 'status'
                """, Integer.class)).isZero();
        Long reviewer = db.queryForObject(MEMBER_INSERT, Long.class,
                "v97-reviewer@example.com", "평가자");
        Long reviewee = db.queryForObject(MEMBER_INSERT, Long.class,
                "v97-reviewee@example.com", "평가대상");
        Long apartmentId = db.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE036', '테스트 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        Long study = db.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '평가 테스트 스터디', '평가 검증', 4, 'COMPLETED')
                RETURNING id
                """, Long.class, apartmentId, reviewer);
        Long reviewId = db.queryForObject("""
                INSERT INTO member_review (study_id, reviewer_id, reviewee_id, liked, content)
                VALUES (?, ?, ?, TRUE, '기존 평가')
                RETURNING id
                """, Long.class, study, reviewer, reviewee);

        migrate(url, null);

        assertThat(db.queryForObject(
                "SELECT status FROM member_review WHERE id = ?",
                String.class,
                reviewId
        )).isEqualTo("PUBLISHED");
        db.update("UPDATE member_review SET status = 'HIDDEN' WHERE id = ?", reviewId);
        Throwable rejected = catchThrowable(
                () -> db.update(
                        "UPDATE member_review SET status = 'DELETED' WHERE id = ?",
                        reviewId
                )
        );
        assertThat(rejected).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_member_review_status");
        assertThat(((SQLException) rootCause(rejected)).getSQLState())
                .isEqualTo("23514");
    }

    @Test
    void 숨긴_평가는_목록과_세_요약값에서_빠진다() {
        Long hiddenId = insertMatrixReviews();

        assertPublishedSummary(2L, 1L, 2L);
        assertThat(memberReviewRepository.findFirstPageByRevieweeIdAndStatus(
                revieweeId,
                PUBLISHED,
                PageRequest.of(0, 10)
        )).hasSize(2).extracting(MemberReview::getId).doesNotContain(hiddenId);
    }

    @Test
    void 복구하면_다음_조회부터_다시_센다() {
        Long hiddenId = insertMatrixReviews();
        jdbcTemplate.update(
                "UPDATE member_review SET status = 'PUBLISHED' WHERE id = ?",
                hiddenId
        );

        assertThat(memberReviewRepository.countByRevieweeIdAndStatus(
                revieweeId,
                PUBLISHED
        )).isEqualTo(3L);
        assertThat(memberReviewRepository
                .countByRevieweeIdAndStatusAndLikedTrue(revieweeId, PUBLISHED))
                .isEqualTo(2L);
        assertThat(memberReviewRepository
                .aggregateTagCountsByRevieweeIdAndStatus(revieweeId, PUBLISHED))
                .extracting(
                        MemberReviewTagCountRow::getTagCode,
                        MemberReviewTagCountRow::getTagCount
                )
                .containsExactly(
                        tuple("PUNCTUAL", 3L),
                        tuple("SHARES_INFO", 1L)
                );
        assertThat(memberReviewRepository.findFirstPageByRevieweeIdAndStatus(
                revieweeId,
                PUBLISHED,
                PageRequest.of(0, 10)
        )).hasSize(3);
    }

    @Test
    void 다음_페이지는_커서_사이의_숨긴_평가를_건너뛴다() {
        Long reviewer2 = insertMember("reviewer2@example.com", "평가자2");
        Long reviewer3 = insertMember("reviewer3@example.com", "평가자3");
        Long reviewer4 = insertMember("reviewer4@example.com", "평가자4");
        Long newestId = insertReviewAt(reviewerId, revieweeId, true,
                Instant.parse("2026-08-04T05:00:00Z"));
        Long hiddenId = insertReviewAt(reviewer2, revieweeId, true,
                Instant.parse("2026-08-03T05:00:00Z"));
        Long olderId = insertReviewAt(reviewer3, revieweeId, false,
                Instant.parse("2026-08-02T05:00:00Z"));
        Long oldestId = insertReviewAt(reviewer4, revieweeId, false,
                Instant.parse("2026-08-01T05:00:00Z"));
        jdbcTemplate.update(
                "UPDATE member_review SET status = 'HIDDEN' WHERE id = ?",
                hiddenId
        );

        List<MemberReview> firstPage =
                memberReviewRepository.findFirstPageByRevieweeIdAndStatus(
                        revieweeId,
                        PUBLISHED,
                        PageRequest.of(0, 1)
                );
        List<MemberReview> nextPage =
                memberReviewRepository.findNextPageByRevieweeIdAndStatus(
                        revieweeId,
                        PUBLISHED,
                        firstPage.get(0).getCreatedAt(),
                        firstPage.get(0).getId(),
                        PageRequest.of(0, 2)
                );

        assertThat(firstPage).extracting(MemberReview::getId)
                .containsExactly(newestId);
        // 상태 조건이 없으면 [hiddenId, olderId]가 된다.
        assertThat(nextPage).extracting(MemberReview::getId)
                .containsExactly(olderId, oldestId);
    }

    @Test
    void 숨긴_평가도_중복_검사와_내가_평가한_대상에는_남는다() {
        insertMatrixReviews();

        assertThat(memberReviewRepository
                .existsByStudyIdAndReviewerIdAndRevieweeId(
                        studyId,
                        hiddenReviewerId,
                        revieweeId
                )).isTrue();
        assertThat(memberReviewRepository
                .findRevieweeIdsByStudyIdAndReviewerId(studyId, hiddenReviewerId))
                .containsExactly(revieweeId);
    }

    /**
     * 평가대상이 받은 평가 3건. 2건은 공개(좋아요 1, PUNCTUAL×2·SHARES_INFO×1),
     * 1건은 숨김(좋아요, PUNCTUAL). 숨긴 평가 ID를 돌려준다.
     */
    private Long insertMatrixReviews() {
        Long reviewer2 = insertMember("reviewer2@example.com", "평가자2");
        hiddenReviewerId = insertMember("reviewer3@example.com", "평가자3");
        Long likedId = insertReview(reviewerId, revieweeId, true);
        Long plainId = insertReview(reviewer2, revieweeId, false);
        Long hiddenId = insertReview(hiddenReviewerId, revieweeId, true);
        insertTag(likedId, "PUNCTUAL");
        insertTag(likedId, "SHARES_INFO");
        insertTag(plainId, "PUNCTUAL");
        insertTag(hiddenId, "PUNCTUAL");
        jdbcTemplate.update(
                "UPDATE member_review SET status = 'HIDDEN' WHERE id = ?",
                hiddenId
        );
        return hiddenId;
    }

    private void assertPublishedSummary(
            long reviewCount,
            long likedCount,
            long punctualCount
    ) {
        assertThat(memberReviewRepository.countByRevieweeIdAndStatus(
                revieweeId,
                PUBLISHED
        )).isEqualTo(reviewCount);
        assertThat(memberReviewRepository
                .countByRevieweeIdAndStatusAndLikedTrue(revieweeId, PUBLISHED))
                .isEqualTo(likedCount);
        assertThat(memberReviewRepository
                .aggregateTagCountsByRevieweeIdAndStatus(revieweeId, PUBLISHED))
                .extracting(
                        MemberReviewTagCountRow::getTagCode,
                        MemberReviewTagCountRow::getTagCount
                )
                .containsExactly(
                        tuple("PUNCTUAL", punctualCount),
                        tuple("SHARES_INFO", 1L)
                );
    }

    private static Throwable rootCause(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    /** V98 바로 아래 버전. Flyway 무료판은 없는 target을 허용하지 않아 실제 파일에서 고른다. */
    private static String previousVersion(String url) {
        MigrationInfo[] all = flyway(url, null).info().all();
        return Arrays.stream(all)
                .map(MigrationInfo::getVersion)
                .filter(version -> version != null && version.compareTo(V98) < 0)
                .max(MigrationVersion::compareTo)
                .orElseThrow()
                .getVersion();
    }

    private static String createDatabase() {
        String database = "member_review_v97_"
                + UUID.randomUUID().toString().replace("-", "");
        jdbc(POSTGRES.getJdbcUrl()).execute("CREATE DATABASE " + database);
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

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }

    private Long insertReview(Long reviewer, Long reviewee, boolean liked) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member_review (
                    study_id, reviewer_id, reviewee_id, liked, content
                ) VALUES (?, ?, ?, ?, '좋은 팀원이었어요.')
                RETURNING id
                """, Long.class, studyId, reviewer, reviewee, liked);
    }

    private Long insertReviewWithRating(Long reviewer, Long reviewee, int rating) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member_review (
                    study_id, reviewer_id, reviewee_id, rating, liked, content
                ) VALUES (?, ?, ?, ?, false, '좋은 팀원이었어요.')
                RETURNING id
                """, Long.class, studyId, reviewer, reviewee, rating);
    }

    private Long insertReviewAt(
            Long reviewer,
            Long reviewee,
            boolean liked,
            Instant createdAt
    ) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member_review (
                    study_id,
                    reviewer_id,
                    reviewee_id,
                    liked,
                    content,
                    created_at
                ) VALUES (?, ?, ?, ?, '익명 평가입니다.', ?)
                RETURNING id
                """, Long.class,
                studyId,
                reviewer,
                reviewee,
                liked,
                Timestamp.from(createdAt)
        );
    }

    private void insertTag(Long reviewId, String tagCode) {
        jdbcTemplate.update("""
                INSERT INTO member_review_tag (review_id, tag_code)
                VALUES (?, ?)
                """, reviewId, tagCode);
    }
}
