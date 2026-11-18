package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.locationledger.LocationLedgerTestSupport;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalChannel;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import com.ssafy.ssabangpalbang.study.repository.StudyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
    @Autowired MemberWithdrawalService memberWithdrawalService;
    @Autowired StudyRepository studyRepository;

    @MockitoBean RefreshTokenStore refreshTokenStore;

    @BeforeEach
    void setUp() {
        LocationLedgerTestSupport.deleteAll(jdbcTemplate);
        for (String table : new String[]{
                "tts_job",
                "chatbot_message",
                "chatbot_conversation",
                "field_visit_start_request",
                "field_participant",
                "field_record_transcript_segment",
                "field_record",
                "checklist_item",
                "checklist",
                "chat_message",
                "file_derivative",
                "file_meta",
                "member_review"
        }) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        jdbcTemplate.update("DELETE FROM residence_evidence_file");
        jdbcTemplate.update("DELETE FROM member_withdrawal");
        jdbcTemplate.update("DELETE FROM field_session");
        jdbcTemplate.update("DELETE FROM study_application");
        jdbcTemplate.update("DELETE FROM study_member");
        jdbcTemplate.update("DELETE FROM study");
        jdbcTemplate.update("DELETE FROM post_comment");
        jdbcTemplate.update("DELETE FROM post");
        jdbcTemplate.update("DELETE FROM notification");
        jdbcTemplate.update("DELETE FROM follow");
        jdbcTemplate.update("DELETE FROM apartment_favorite");
        jdbcTemplate.update("DELETE FROM apartment_review");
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
        // MENTOR-02: 남의 공개 리포트에 남긴 별점도 지운다.
        Long ratedStudyId = insertStudy(apartmentId, otherId, "COMPLETED");
        Long ratedSessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, ended_at)
                VALUES (?, 'ENDED', now()) RETURNING id
                """, Long.class, ratedStudyId);
        Long ratedReportId = jdbcTemplate.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status)
                VALUES (?, ?, ?, 'DONE') RETURNING id
                """, Long.class, ratedStudyId, apartmentId, ratedSessionId);
        jdbcTemplate.update(
                "INSERT INTO report_rating (report_id, member_id, score) VALUES (?, ?, 4), (?, ?, 5)",
                ratedReportId, memberId, ratedReportId, otherId
        );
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
                "fcm_token",
                "report_rating"
        }) {
            assertThat(count(table + " WHERE member_id = ?", memberId))
                    .as(table)
                    .isZero();
        }
        assertThat(count("follow WHERE following_id = ?", memberId)).isZero();
        assertThat(count("report_rating WHERE member_id = ?", otherId)).isOne();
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
    void 파기하면_챗봇_임장_기록_받은_평가를_지우고_채팅과_쓴_평가는_남긴다() {
        GpsData data = insertGpsData("BE037P");

        assertThat(memberDataPurgeService.purge(data.withdrawalId(false))).isTrue();

        assertThat(count("chatbot_conversation WHERE member_id = ?", data.memberId())).isZero();
        assertThat(count("chatbot_message")).isZero();
        assertThat(count("field_visit_start_request WHERE member_id = ?", data.memberId())).isZero();
        assertThat(count("field_record_transcript_segment")).isZero();
        assertThat(count(
                "field_record WHERE author_id = ? AND text_content IS NULL AND deleted_at IS NOT NULL",
                data.memberId()
        )).isOne();
        assertThat(count("member_review WHERE reviewee_id = ?", data.memberId())).isZero();
        assertThat(count("file_meta WHERE owner_id = ? AND original_name IS NOT NULL", data.memberId()))
                .isZero();

        assertThat(count("member_review WHERE reviewer_id = ?", data.memberId())).isOne();
        assertThat(count(
                "chat_message WHERE sender_id = ? AND content IS NOT NULL AND deleted_at IS NULL",
                data.memberId()
        )).isOne();
        assertThat(actorNotificationTypes(data.memberId()))
                .containsExactlyInAnyOrder("MESSAGE", "STUDY_NOTICE_CREATED");
        assertThat(memberDataPurgeService.findFilesToErase(100))
                .extracting(file -> file.fileId())
                .containsExactly(data.photoFileId());
    }

    @Test
    void 글도_삭제를_고르면_채팅_본문과_쓴_평가_채팅_사진까지_지운다() {
        GpsData data = insertGpsData("BE037Q");

        assertThat(memberDataPurgeService.purge(data.withdrawalId(true))).isTrue();

        assertThat(count(
                "chat_message WHERE sender_id = ? AND content IS NULL AND deleted_at IS NOT NULL",
                data.memberId()
        )).isOne();
        assertThat(count("member_review WHERE reviewer_id = ?", data.memberId())).isZero();
        assertThat(actorNotificationTypes(data.memberId()))
                .containsExactly("STUDY_NOTICE_CREATED");
        assertThat(memberDataPurgeService.findFilesToErase(100))
                .extracting(file -> file.fileId())
                .containsExactly(data.photoFileId(), data.chatImageFileId());
    }

    @Test
    void 파기하면_위치_동의_이력과_시작_위치_해시는_지우고_위치_이용_기록_원장은_남긴다() {
        GpsData data = insertGpsData("BE032W");
        for (String purpose : new String[]{"FIELD_VISIT_START_CHECK", "HOME_WEATHER"}) {
            jdbcTemplate.update("""
                    INSERT INTO location_usage_ledger (member_id, purpose, processing_type, outcome, consent_state)
                    VALUES (?, ?, 'USE', 'USED', 'NONE')
                    """, data.memberId(), purpose);
        }
        jdbcTemplate.update("""
                INSERT INTO location_consent_event (member_id, event_type, notice_version)
                VALUES (?, 'AGREED', 'gps-location-v1')
                """, data.memberId());

        assertThat(memberDataPurgeService.purge(data.withdrawalId(false))).isTrue();

        assertThat(count("location_usage_ledger WHERE member_id = ?", data.memberId())).isEqualTo(2);
        assertThat(count("location_consent_event WHERE member_id = ?", data.memberId())).isZero();
        assertThat(count("field_visit_start_request WHERE member_id = ?", data.memberId())).isZero();
    }

    private List<String> actorNotificationTypes(Long actorId) {
        return jdbcTemplate.queryForList(
                "SELECT type FROM notification WHERE actor_id = ?",
                String.class,
                actorId
        );
    }

    @Test
    void 파기하면_내가_요청한_팔방이_음성_작업을_지우고_음성_파일을_지울_대상에_올린다() {
        GpsData data = insertGpsData("BE037T");
        Long audioFileId = insertFile(data.memberId(), "TTS_AUDIO", "tts-audio/BE037T.wav");
        jdbcTemplate.update("""
                INSERT INTO tts_job (text_hash, voice, text_content, status, owner_id, audio_file_id, requested_at)
                VALUES ('BE037T', 'PLAYFUL', '오늘 임장 수고 많았어요.', 'DONE', ?, ?, now())
                """, data.memberId(), audioFileId);

        assertThat(memberDataPurgeService.purge(data.withdrawalId(false))).isTrue();

        assertThat(count("tts_job WHERE owner_id = ?", data.memberId())).isZero();
        assertThat(memberDataPurgeService.findFilesToErase(100))
                .extracting(file -> file.fileId())
                .containsExactlyInAnyOrder(data.photoFileId(), audioFileId);
    }

    @Test
    void 비식별_사본은_원본보다_먼저_지울_대상에_오른다() {
        GpsData data = insertGpsData("BE037S");
        Long copyFileId = insertFile(data.memberId(), "FIELD_PHOTO", "BE037S/copy.jpg");
        jdbcTemplate.update("""
                INSERT INTO file_derivative (source_file_id, derivative_file_id, derivative_kind, version, status)
                VALUES (?, ?, 'PUBLIC_REDACTED', 1, 'READY')
                """, data.photoFileId(), copyFileId);

        assertThat(memberDataPurgeService.purge(data.withdrawalId(false))).isTrue();

        // 원본을 먼저 지우면 사본은 DB에서만 삭제 표시돼 저장소 객체가 남는다.
        assertThat(memberDataPurgeService.findFilesToErase(100))
                .extracting(file -> file.fileId())
                .containsExactly(copyFileId, data.photoFileId());
    }

    @Test
    void 파기_전이거나_탈퇴하지_않은_회원의_파일은_지울_대상이_아니다() {
        GpsData data = insertGpsData("BE037R");
        data.withdrawalId(false);
        jdbcTemplate.update("UPDATE file_meta SET expires_at = now() - interval '1 day'");

        assertThat(memberDataPurgeService.findFilesToErase(100)).isEmpty();
    }

    private record GpsData(
            Long memberId,
            Long photoFileId,
            Long chatImageFileId,
            java.util.function.Function<Boolean, Long> withdrawal
    ) {
        Long withdrawalId(boolean deleteContents) {
            return withdrawal.apply(deleteContents);
        }
    }

    /** 탈퇴 회원이 챗봇·임장·채팅·평가 데이터를 남긴 상태를 만든다. 다른 회원 데이터도 하나씩 섞는다. */
    private GpsData insertGpsData(String complexCode) {
        Long memberId = insertWithdrawnMember(complexCode + "@example.com", "떠남" + complexCode);
        Long otherId = insertMember(complexCode + "-o@example.com", "남음" + complexCode, "ACTIVE");
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, '임장 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class, complexCode);
        Long conversationId = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_conversation (member_id, apartment_id)
                VALUES (?, ?) RETURNING id
                """, Long.class, memberId, apartmentId);
        jdbcTemplate.update("""
                INSERT INTO chatbot_message (conversation_id, role, content)
                VALUES (?, 'USER', '우리 집 근처 학교 알려줘')
                """, conversationId);

        Long studyId = insertStudy(apartmentId, otherId, "COMPLETED");
        Long sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, ended_at)
                VALUES (?, 'ENDED', now()) RETURNING id
                """, Long.class, studyId);
        Long participantId = jdbcTemplate.queryForObject("""
                INSERT INTO field_participant (session_id, member_id, status, ended_at)
                VALUES (?, ?, 'ENDED', now()) RETURNING id
                """, Long.class, sessionId, memberId);
        jdbcTemplate.update("""
                INSERT INTO field_visit_start_request (
                    member_id, study_id, session_id, participant_id,
                    client_request_id, request_fingerprint
                ) VALUES (?, ?, ?, ?, 'start-1', 'location-hash')
                """, memberId, studyId, sessionId, participantId);
        Long checklistId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist (session_id, member_id) VALUES (?, ?) RETURNING id
                """, Long.class, sessionId, memberId);
        Long itemId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order)
                VALUES (?, 'SAFETY', '조명', 1) RETURNING id
                """, Long.class, checklistId);
        Long photoFileId = insertFile(memberId, "FIELD_PHOTO", complexCode + "/photo.jpg");
        Long chatImageFileId = insertFile(memberId, "CHAT_IMAGE", complexCode + "/chat.jpg");
        insertFile(otherId, "FIELD_PHOTO", complexCode + "/other.jpg");
        Long recordId = jdbcTemplate.queryForObject("""
                INSERT INTO field_record (
                    session_id, checklist_item_id, author_id, source_type,
                    text_content, photo_file_id, client_request_id
                ) VALUES (?, ?, ?, 'PHOTO', '현관 앞 가로등이 어두움', ?, ?)
                RETURNING id
                """, Long.class, sessionId, itemId, memberId, photoFileId, complexCode + "-record");
        jdbcTemplate.update("""
                INSERT INTO field_record_transcript_segment (field_record_id, seq, start_ms, end_ms, text_content)
                VALUES (?, 0, 0, 1000, '목소리 전사')
                """, recordId);

        jdbcTemplate.update("""
                INSERT INTO chat_message (study_id, sender_id, message_type, content)
                VALUES (?, ?, 'TEXT', '내일 몇 시에 만나요?')
                """, studyId, memberId);
        jdbcTemplate.update("""
                INSERT INTO member_review (study_id, reviewer_id, reviewee_id, content)
                VALUES (?, ?, ?, '준비를 많이 해 왔어요'), (?, ?, ?, '시간을 잘 지켜요')
                """, studyId, otherId, memberId, studyId, memberId, otherId);
        jdbcTemplate.update("""
                INSERT INTO notification (recipient_id, actor_id, type, body, idempotency_key)
                VALUES (?, ?, 'MEMBER_FOLLOWED', '''떠남''님이 회원님을 팔로우하기 시작했어요.', ?),
                       (?, ?, 'STUDY_APPLICATION_SUBMITTED', '''떠남''님이 스터디에 참여를 신청했어요.', ?),
                       (?, ?, 'MESSAGE', '다음 임장도 같이 가요', ?),
                       (?, ?, 'STUDY_NOTICE_CREATED', '스터디 공지', ?)
                """,
                otherId, memberId, complexCode + "-follow",
                otherId, memberId, complexCode + "-apply",
                otherId, memberId, complexCode + "-message",
                otherId, memberId, complexCode + "-notice");

        return new GpsData(
                memberId,
                photoFileId,
                chatImageFileId,
                deleteContents -> insertWithdrawal(memberId, deleteContents, Duration.ofDays(15))
        );
    }

    private Long insertFile(Long ownerId, String fileUsage, String s3Key) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, file_usage, original_name, s3_key, upload_status)
                VALUES (?, ?, '내 사진.jpg', ?, 'COMPLETED')
                RETURNING id
                """, Long.class, ownerId, fileUsage, s3Key);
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

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void withdrawalAcceptanceLogsIdsAndChannelAfterCommitWithoutPersonalData(CapturedOutput output) {
        Long memberId = insertMember("t3log@example.test", "로그확인회원", "ACTIVE");

        memberWithdrawalService.requestWithdrawal(memberId, MemberWithdrawalChannel.WEB, false);

        Long withdrawalId = jdbcTemplate.queryForObject(
                "SELECT id FROM member_withdrawal WHERE member_id = ?",
                Long.class,
                memberId
        );
        assertThat(output.getOut() + output.getErr())
                .contains("[member-withdrawal]")
                .contains("memberId=" + memberId + " withdrawalId=" + withdrawalId + " channel=WEB")
                .doesNotContain("t3log@example.test")
                .doesNotContain("로그확인회원");
    }

    @Test
    void purgeDeletesNotificationsWhoseBodyCarriesWithdrawnActorNickname() {
        Long memberId = insertWithdrawnMember("t3a@example.test", "떠나는알림회원");
        Long otherId = insertMember("t3a-b@example.test", "받는회원", "ACTIVE");
        Long leaderId = insertMember("t3a-c@example.test", "스터디장", "ACTIVE");
        Long apartmentId = insertApartment("BE016A");
        Long studyId = insertStudy(apartmentId, leaderId, "RECRUITING");
        insertNotification(otherId, memberId, "MEMBER_FOLLOWED", "'떠나는알림회원'님이 팔로우했어요.", "t3a-follow");
        insertNotification(leaderId, memberId, "STUDY_APPLICATION_SUBMITTED",
                "떠나는알림회원님이 스터디에 신청했어요.", "t3a-apply");
        insertNotification(memberId, otherId, "MEMBER_FOLLOWED", "'받는회원'님이 팔로우했어요.", "t3a-received");
        insertNotification(otherId, null, "REPORT_COMPLETED", "리포트가 완성됐어요.", "t3a-system");
        insertNotification(otherId, leaderId, "MEMBER_FOLLOWED", "'스터디장'님이 팔로우했어요.", "t3a-unrelated");
        Long withdrawalId = insertWithdrawal(memberId, false, Duration.ofDays(15));

        assertThat(memberDataPurgeService.purge(withdrawalId)).isTrue();

        assertThat(count(
                "notification WHERE actor_id = ? AND type IN ('MEMBER_FOLLOWED', 'STUDY_APPLICATION_SUBMITTED')",
                memberId
        )).isZero();
        assertThat(count("notification WHERE recipient_id = ?", memberId)).isZero();
        assertThat(count("notification WHERE idempotency_key IN ('t3a-system', 't3a-unrelated')"))
                .isEqualTo(2);
        assertThat(studyStatus(studyId)).isEqualTo("RECRUITING");
    }

    @Test
    void 탈퇴_파기는_거주_증빙_파기를_예약한다() {
        Long memberId = insertWithdrawnMember("t221@example.test", "증빙탈퇴");
        Long otherId = insertMember("t221-o@example.test", "증빙남는회원", "ACTIVE");
        // 저장 완료(예약 없음), 업로드 방치 예약(미래), 이미 앞선 취소 예약(과거), 이미 파기된 행, 다른 회원 행
        Long stored = insertEvidence(memberId, "STORED", null, null, false);
        Long pending = insertEvidence(memberId, "PENDING", Duration.ofDays(1), "UPLOAD_ABANDONED", false);
        Long canceled = insertEvidence(memberId, "STORED", Duration.ofDays(-1), "CANCELED", false);
        Long destroyed = insertEvidence(memberId, "DESTROYED", Duration.ofDays(-2), "RETENTION_EXPIRED", true);
        Long others = insertEvidence(otherId, "STORED", null, null, false);
        Map<String, Object> destroyedBefore = evidence(destroyed);
        Map<String, Object> canceledBefore = evidence(canceled);
        Long withdrawalId = insertWithdrawal(memberId, false, Duration.ofDays(15));

        assertThat(memberDataPurgeService.purge(withdrawalId)).isTrue();

        for (Long id : List.of(stored, pending)) {
            assertThat(evidence(id))
                    .containsEntry("destroy_reason", "MEMBER_PURGED")
                    .containsEntry("destroyed_at", null);
            assertThat(((Timestamp) evidence(id).get("destroy_after")).toInstant()).isBeforeOrEqualTo(Instant.now());
        }
        // 더 이른 예약은 시각·사유를 그대로 둔다.
        assertThat(evidence(canceled))
                .containsEntry("destroy_after", canceledBefore.get("destroy_after"))
                .containsEntry("destroy_reason", "CANCELED");
        assertThat(evidence(destroyed)).isEqualTo(destroyedBefore);
        assertThat(evidence(others))
                .containsEntry("destroy_after", null)
                .containsEntry("destroy_reason", null);
    }

    @Test
    void purgeClearsStudyApplicationIntroButKeepsStatus() {
        Long memberId = insertWithdrawnMember("t3b@example.test", "떠나는신청자");
        Long otherId = insertMember("t3b-o@example.test", "남는신청자", "ACTIVE");
        Long leaderId = insertMember("t3b-c@example.test", "신청받는스터디장", "ACTIVE");
        Long apartmentId = insertApartment("BE016B");
        Long studyId = insertStudy(apartmentId, leaderId, "RECRUITING");
        Long applicationId = jdbcTemplate.queryForObject("""
                INSERT INTO study_application (study_id, applicant_id, intro, status, decided_at)
                VALUES (?, ?, '테스트 소개', 'REJECTED', now())
                RETURNING id
                """, Long.class, studyId, memberId);
        Long otherApplicationId = jdbcTemplate.queryForObject("""
                INSERT INTO study_application (study_id, applicant_id, intro)
                VALUES (?, ?, '남는 소개')
                RETURNING id
                """, Long.class, studyId, otherId);
        Long withdrawalId = insertWithdrawal(memberId, false, Duration.ofDays(15));

        assertThat(memberDataPurgeService.purge(withdrawalId)).isTrue();

        assertThat(jdbcTemplate.queryForMap(
                "SELECT intro, status, decided_at FROM study_application WHERE id = ?",
                applicationId
        )).containsEntry("intro", null)
                .containsEntry("status", "REJECTED")
                .doesNotContainEntry("decided_at", null);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT intro FROM study_application WHERE id = ?",
                String.class,
                otherApplicationId
        )).isEqualTo("남는 소개");
    }

    @Test
    void purgeDeletesSentMessagesOnlyWhenDeleteContents() {
        Long keepingId = insertWithdrawnMember("t3c-keep@example.test", "쪽지남김");
        Long deletingId = insertWithdrawnMember("t3c-delete@example.test", "쪽지지움");
        Long recipientId = insertMember("t3c-r@example.test", "쪽지받는회원", "ACTIVE");
        insertNotification(recipientId, keepingId, "MESSAGE", "남는 쪽지", "t3c-keep");
        insertNotification(recipientId, deletingId, "MESSAGE", "지울 쪽지", "t3c-delete");
        Long keepingWithdrawalId = insertWithdrawal(keepingId, false, Duration.ofDays(15));
        Long deletingWithdrawalId = insertWithdrawal(deletingId, true, Duration.ofDays(15));

        assertThat(memberDataPurgeService.purge(keepingWithdrawalId)).isTrue();
        assertThat(memberDataPurgeService.purge(deletingWithdrawalId)).isTrue();

        assertThat(count("notification WHERE actor_id = ? AND type = 'MESSAGE'", keepingId))
                .isOne();
        assertThat(count("notification WHERE actor_id = ? AND type = 'MESSAGE'", deletingId))
                .isZero();
        // 남긴 쪽지의 발신자는 채팅과 같이 익명화된 닉네임으로 보인다.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE id = ?",
                String.class,
                keepingId
        )).startsWith("탈퇴회원#");
    }

    @Test
    void purgeClearsPostCommentAndReviewBodiesOnlyWhenDeleteContents() {
        Long deletingId = insertWithdrawnMember("t3d-delete@example.test", "본문지움");
        Long keepingId = insertWithdrawnMember("t3d-keep@example.test", "본문남김");
        Long apartmentId = insertApartment("BE016D");
        Long otherApartmentId = insertApartment("BE016E");
        Long livePostId = insertPost(deletingId, "남아 있던 본문", false);
        Long deletedPostId = insertPost(deletingId, "이미 지운 본문", true);
        Long keptPostId = insertPost(keepingId, "남길 본문", false);
        Long commentId = insertComment(livePostId, deletingId, "지울 댓글", false);
        Long deletedCommentId = insertComment(keptPostId, deletingId, "이미 지운 댓글", true);
        Long keptCommentId = insertComment(keptPostId, keepingId, "남길 댓글", false);
        Long reviewId = insertReview(apartmentId, deletingId, "PUBLISHED", null, "지울 리뷰");
        Long authorDeletedReviewId = insertReview(otherApartmentId, deletingId, "DELETED", "AUTHOR", "이미 지운 리뷰");
        Long keptReviewId = insertReview(apartmentId, keepingId, "PUBLISHED", null, "남길 리뷰");

        assertThat(memberDataPurgeService.purge(
                insertWithdrawal(deletingId, true, Duration.ofDays(15))
        )).isTrue();
        assertThat(memberDataPurgeService.purge(
                insertWithdrawal(keepingId, false, Duration.ofDays(15))
        )).isTrue();

        for (Long postId : new Long[]{livePostId, deletedPostId}) {
            assertThat(count(
                    "post WHERE id = ? AND title = ? AND content = ? AND deleted_at IS NOT NULL",
                    postId,
                    MemberDataPurgeRepository.PURGED_POST_TITLE,
                    MemberDataPurgeRepository.PURGED_POST_CONTENT
            )).as("post %d", postId).isOne();
        }
        for (Long id : new Long[]{commentId, deletedCommentId}) {
            assertThat(count("post_comment WHERE id = ? AND content = '' AND deleted_at IS NOT NULL", id))
                    .as("comment %d", id)
                    .isOne();
        }
        assertThat(jdbcTemplate.queryForMap(
                "SELECT content, status, deleted_reason FROM apartment_review WHERE id = ?",
                reviewId
        )).containsEntry("content", null)
                .containsEntry("status", "DELETED")
                .containsEntry("deleted_reason", "WITHDRAWAL");
        assertThat(jdbcTemplate.queryForMap(
                "SELECT content, status, deleted_reason FROM apartment_review WHERE id = ?",
                authorDeletedReviewId
        )).containsEntry("content", null)
                .containsEntry("status", "DELETED")
                .containsEntry("deleted_reason", "AUTHOR");

        assertThat(count("post WHERE id = ? AND title = '제목' AND content = '남길 본문' AND deleted_at IS NULL", keptPostId))
                .isOne();
        assertThat(count("post_comment WHERE id = ? AND content = '남길 댓글' AND deleted_at IS NULL", keptCommentId))
                .isOne();
        assertThat(count("apartment_review WHERE id = ? AND content = '남길 리뷰' AND status = 'PUBLISHED'", keptReviewId))
                .isOne();
    }

    private Long insertApartment(String complexCode) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, '파기 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class, complexCode);
    }

    private void insertNotification(
            Long recipientId,
            Long actorId,
            String type,
            String body,
            String idempotencyKey
    ) {
        jdbcTemplate.update("""
                INSERT INTO notification (recipient_id, actor_id, type, body, idempotency_key)
                VALUES (?, ?, ?, ?, ?)
                """, recipientId, actorId, type, body, idempotencyKey);
    }

    private Long insertPost(Long authorId, String content, boolean deleted) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content, deleted_at)
                VALUES ('FREE', ?, '제목', ?, CASE WHEN ? THEN now() END)
                RETURNING id
                """, Long.class, authorId, content, deleted);
    }

    private Long insertComment(Long postId, Long authorId, String content, boolean deleted) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post_comment (post_id, author_id, content, deleted_at)
                VALUES (?, ?, ?, CASE WHEN ? THEN now() END)
                RETURNING id
                """, Long.class, postId, authorId, content, deleted);
    }

    private Long insertReview(
            Long apartmentId,
            Long memberId,
            String status,
            String deletedReason,
            String content
    ) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment_review (
                    apartment_id, member_id, rating, content, experience_type, status, deleted_reason
                ) VALUES (?, ?, 4.5, ?, 'VISITED', ?, ?)
                RETURNING id
                """, Long.class, apartmentId, memberId, content, status, deletedReason);
    }

    private Long insertEvidence(
            Long memberId,
            String status,
            Duration destroyAfterOffset,
            String reason,
            boolean destroyed
    ) {
        String key = "residence-evidence/test/" + UUID.randomUUID();
        Timestamp destroyAfter = destroyAfterOffset == null
                ? null
                : Timestamp.from(Instant.now().plus(destroyAfterOffset));
        return jdbcTemplate.queryForObject("""
                INSERT INTO residence_evidence_file (
                    member_id, status, upload_key, object_key, content_type, size_bytes,
                    upload_expires_at, destroy_after, destroy_reason, destroyed_at
                ) VALUES (?, ?, ?, ?, 'image/png', 100, now() + interval '15 minutes', ?, ?,
                    CASE WHEN ? THEN now() END)
                RETURNING id
                """, Long.class, memberId, status, key + "/upload",
                "PENDING".equals(status) ? null : key + "/final",
                destroyAfter, reason, destroyed);
    }

    private Map<String, Object> evidence(Long id) {
        return jdbcTemplate.queryForMap(
                "SELECT status, destroy_after, destroy_reason, destroyed_at, updated_at FROM residence_evidence_file WHERE id = ?",
                id
        );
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
