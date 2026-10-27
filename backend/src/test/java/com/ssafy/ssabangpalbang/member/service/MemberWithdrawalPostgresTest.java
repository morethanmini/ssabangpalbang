package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import com.ssafy.ssabangpalbang.study.repository.StudyRepository;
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
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class MemberWithdrawalPostgresTest {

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
    @Autowired MemberDataPurgeService memberDataPurgeService;
    @Autowired MemberWithdrawalRecoveryService memberWithdrawalRecoveryService;
    @Autowired MemberWithdrawalRepository memberWithdrawalRepository;
    @Autowired StudyRepository studyRepository;

    @MockitoBean RefreshTokenStore refreshTokenStore;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM member_withdrawal");
        jdbcTemplate.update("DELETE FROM field_session");
        jdbcTemplate.update("DELETE FROM study_member");
        jdbcTemplate.update("DELETE FROM study");
        jdbcTemplate.update("DELETE FROM post_comment");
        jdbcTemplate.update("DELETE FROM post");
        jdbcTemplate.update("DELETE FROM notification");
        jdbcTemplate.update("DELETE FROM follow");
        jdbcTemplate.update("DELETE FROM apartment_favorite");
        jdbcTemplate.update("DELETE FROM apartment");
        jdbcTemplate.update("DELETE FROM fcm_token");
        jdbcTemplate.update("DELETE FROM social_account");
        jdbcTemplate.update("DELETE FROM member_preference");
        jdbcTemplate.update("DELETE FROM member");
    }

    @Test
    void V41이_적용되고_회원당_처리_대기_탈퇴는_하나뿐이다() {
        Integer v41Applied = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM flyway_schema_history
                WHERE version = '41'
                  AND success = TRUE
                """, Integer.class);
        assertThat(v41Applied).isEqualTo(1);

        Long memberId = insertWithdrawnMember("dup@example.com", "중복탈퇴");
        insertWithdrawal(memberId, false, Duration.ofDays(1));

        assertThatThrownBy(() -> insertWithdrawal(
                memberId,
                false,
                Duration.ofDays(1)
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 유예가_끝난_회원의_개인정보를_파기하고_고른_글을_지운다() {
        Long memberId = insertWithdrawnMember("gone@example.com", "떠나는회원");
        Long otherId = insertMember("stay@example.com", "남는회원", "ACTIVE");
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE031', '테스트 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        jdbcTemplate.update("""
                INSERT INTO social_account (member_id, provider, social_user_id, email)
                VALUES (?, 'KAKAO', 'kakao-gone', 'gone@example.com')
                """, memberId);
        jdbcTemplate.update(
                "INSERT INTO member_preference (member_id) VALUES (?)",
                memberId
        );
        jdbcTemplate.update(
                "INSERT INTO apartment_favorite (member_id, apartment_id) VALUES (?, ?)",
                memberId,
                apartmentId
        );
        jdbcTemplate.update(
                "INSERT INTO follow (follower_id, following_id) VALUES (?, ?)",
                otherId,
                memberId
        );
        jdbcTemplate.update("""
                INSERT INTO notification (recipient_id, type, idempotency_key)
                VALUES (?, 'FOLLOW', 'be031-notification')
                """, memberId);
        jdbcTemplate.update("""
                INSERT INTO fcm_token (member_id, token, device_id)
                VALUES (?, 'fcm-gone', 'device-gone')
                """, memberId);
        Long postId = jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '떠나는 글', '본문')
                RETURNING id
                """, Long.class, memberId);
        Long otherPostId = jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '남는 글', '본문')
                RETURNING id
                """, Long.class, otherId);
        jdbcTemplate.update("""
                INSERT INTO post_comment (post_id, author_id, content)
                VALUES (?, ?, '떠나는 댓글')
                """, otherPostId, memberId);
        Long withdrawalId = insertWithdrawal(
                memberId,
                true,
                Duration.ofDays(15)
        );

        assertThat(memberDataPurgeService.findPurgeDueIds(100))
                .containsExactly(withdrawalId);
        assertThat(memberDataPurgeService.purge(withdrawalId)).isTrue();

        for (String table : new String[]{
                "social_account",
                "member_preference",
                "apartment_favorite",
                "fcm_token"
        }) {
            assertThat(count(table + " WHERE member_id = ?", memberId))
                    .as(table)
                    .isZero();
        }
        assertThat(count("follow WHERE following_id = ?", memberId)).isZero();
        assertThat(count("notification WHERE recipient_id = ?", memberId))
                .isZero();

        Map<String, Object> member = jdbcTemplate.queryForMap(
                "SELECT email, nickname, password_hash, status FROM member WHERE id = ?",
                memberId
        );
        assertThat((String) member.get("email"))
                .startsWith("withdrawn-")
                .endsWith("@deleted.invalid");
        assertThat((String) member.get("nickname")).startsWith("탈퇴회원#");
        assertThat(member.get("password_hash")).isNull();
        assertThat(member.get("status")).isEqualTo("WITHDRAWN");

        assertThat(count("post WHERE id = ? AND deleted_at IS NOT NULL", postId))
                .isOne();
        assertThat(count("post WHERE id = ? AND deleted_at IS NULL", otherPostId))
                .isOne();
        assertThat(count(
                "post_comment WHERE author_id = ? AND deleted_at IS NOT NULL",
                memberId
        )).isOne();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM member_withdrawal WHERE id = ?",
                String.class,
                withdrawalId
        )).isEqualTo("COMPLETED");
        verify(refreshTokenStore).revokeAll(memberId);

        assertThat(memberDataPurgeService.purge(withdrawalId)).isFalse();
    }

    @Test
    void 스터디장이_파기되면_운영_중_스터디를_취소하고_스터디원에게_알린다() {
        Long leaderId = insertWithdrawnMember("leader@example.com", "떠나는스터디장");
        Long memberId = insertMember("crew@example.com", "스터디원", "ACTIVE");
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE037', '테스트 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        Long inProgressId = insertStudy(apartmentId, leaderId, "IN_PROGRESS");
        Long recruitingId = insertStudy(apartmentId, leaderId, "RECRUITING");
        Long completedId = insertStudy(apartmentId, leaderId, "COMPLETED");
        jdbcTemplate.update("""
                INSERT INTO study_member (study_id, member_id, role)
                VALUES (?, ?, 'LEADER'), (?, ?, 'MEMBER')
                """, inProgressId, leaderId, inProgressId, memberId);
        Long withdrawalId = insertWithdrawal(leaderId, false, Duration.ofDays(15));

        assertThat(memberDataPurgeService.purge(withdrawalId)).isTrue();

        assertThat(studyStatus(inProgressId)).isEqualTo("CANCELED");
        assertThat(studyStatus(recruitingId)).isEqualTo("CANCELED");
        assertThat(studyStatus(completedId)).isEqualTo("COMPLETED");
        assertThat(count(
                "notification WHERE recipient_id = ? AND type = 'STUDY_CANCELED'",
                memberId
        )).isOne();
    }

    @Test
    void 스터디장이_탈퇴_유예_중이면_모집_목록에서_빠지고_임장_중인_스터디가_있으면_파기를_미룬다() {
        Long leaderId = insertWithdrawnMember("leaving@example.com", "유예중스터디장");
        Long activeLeaderId = insertMember("stay@example.com", "남는스터디장", "ACTIVE");
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE037G', '유예 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        insertStudy(apartmentId, leaderId, "RECRUITING");
        insertStudy(apartmentId, activeLeaderId, "RECRUITING");
        Long inProgressId = insertStudy(apartmentId, leaderId, "IN_PROGRESS");
        Long sessionId = jdbcTemplate.queryForObject(
                "INSERT INTO field_session (study_id) VALUES (?) RETURNING id",
                Long.class, inProgressId);
        Long withdrawalId = insertWithdrawal(leaderId, false, Duration.ofDays(15));

        assertThat(studyRepository.countRecruitingByApartmentId(apartmentId)).isOne();

        assertThat(memberDataPurgeService.purge(withdrawalId)).isFalse();
        assertThat(studyStatus(inProgressId)).isEqualTo("IN_PROGRESS");
        assertThat(count("member_withdrawal WHERE id = ? AND status = 'PENDING'", withdrawalId)).isOne();

        jdbcTemplate.update("UPDATE field_session SET status = 'ENDED', ended_at = now() WHERE id = ?", sessionId);

        assertThat(memberDataPurgeService.purge(withdrawalId)).isTrue();
        assertThat(studyStatus(inProgressId)).isEqualTo("CANCELED");
    }

    @Test
    void 유예_중이면_복구되고_파기_대상에서_빠진다() {
        Long memberId = insertWithdrawnMember("back@example.com", "돌아온회원");
        Long withdrawalId = insertWithdrawal(
                memberId,
                false,
                Duration.ofDays(3)
        );

        assertThat(memberWithdrawalRecoveryService.isPendingEmail(
                "back@example.com"
        )).isTrue();
        assertThatThrownBy(() -> memberWithdrawalRecoveryService
                .restoreOrReject(memberId, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AUTH_MEMBER_WITHDRAWAL_PENDING);

        memberWithdrawalRecoveryService.restoreOrReject(memberId, true);

        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, deleted_at FROM member WHERE id = ?",
                memberId
        )).containsEntry("status", "ACTIVE").containsEntry("deleted_at", null);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM member_withdrawal WHERE id = ?",
                String.class,
                withdrawalId
        )).isEqualTo("CANCELLED");
        assertThat(memberWithdrawalRecoveryService.isPendingEmail(
                "back@example.com"
        )).isFalse();
    }

    private Long insertWithdrawnMember(String email, String nickname) {
        return insertMember(email, nickname, "WITHDRAWN");
    }

    private Long insertMember(String email, String nickname, String status) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname, status, deleted_at)
                VALUES (?, 'hash', ?, ?, CASE WHEN ? = 'WITHDRAWN' THEN now() END)
                RETURNING id
                """, Long.class, email, nickname, status, status);
    }

    private Long insertWithdrawal(
            Long memberId,
            boolean deleteContents,
            Duration requestedAgo
    ) {
        Instant requestedAt = Instant.now().minus(requestedAgo);
        return jdbcTemplate.queryForObject("""
                INSERT INTO member_withdrawal (
                    member_id, channel, delete_contents, status,
                    requested_at, purge_scheduled_at
                ) VALUES (?, 'APP', ?, 'PENDING', ?, ?)
                RETURNING id
                """,
                Long.class,
                memberId,
                deleteContents,
                Timestamp.from(requestedAt),
                Timestamp.from(requestedAt.plus(Duration.ofDays(14)))
        );
    }

    private Long insertStudy(Long apartmentId, Long leaderId, String status) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '스터디', '목표', 4, ?)
                RETURNING id
                """, Long.class, apartmentId, leaderId, status);
    }

    private String studyStatus(Long studyId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM study WHERE id = ?",
                String.class,
                studyId
        );
    }

    private int count(String fromWhere, Object... args) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + fromWhere,
                Integer.class,
                args
        );
    }
}
