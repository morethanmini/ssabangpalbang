package com.ssafy.ssabangpalbang.study.repository;

import com.ssafy.ssabangpalbang.chat.repository.ChatMessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-035: 스터디 상세·내 스터디 목록의 안 읽은 채팅 수가 채팅방 unread-count API와 같은 개인 차단 기준을
 * 쓰는지 실제 PostgreSQL에서 확인한다. 차단한 회원이 보낸 TEXT·IMAGE는 빼고, SYSTEM은 유지하며,
 * 차단당한 쪽과 제3자의 수는 바뀌지 않고, 해제하면 다시 센다.
 */
@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(StudyDetailQueryRepository.class)
@Testcontainers
class StudyUnreadChatBlockPostgresTest {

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
    private StudyDetailQueryRepository studyDetailQueryRepository;

    @Autowired
    private StudyRepository studyRepository;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long studyId;
    private Long viewerId;
    private Long blockedId;
    private Long otherId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
                "INSERT INTO apartment (complex_code, name, longitude, latitude) "
                        + "VALUES ('BLOCK-UNREAD', '차단 테스트 아파트', 127.0, 37.5)"
        );
        Long apartmentId = jdbcTemplate.queryForObject(
                "SELECT id FROM apartment WHERE complex_code = 'BLOCK-UNREAD'", Long.class
        );
        viewerId = insertMember("viewer@example.com", "viewer");
        blockedId = insertMember("blocked@example.com", "blocked");
        otherId = insertMember("other@example.com", "other");

        jdbcTemplate.update(
                "INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, 'goal', 5)",
                apartmentId, otherId
        );
        studyId = jdbcTemplate.queryForObject(
                "SELECT id FROM study WHERE leader_id = ?", Long.class, otherId
        );
        for (Long memberId : new Long[]{viewerId, blockedId, otherId}) {
            jdbcTemplate.update(
                    "INSERT INTO study_member (study_id, member_id) VALUES (?, ?)", studyId, memberId
            );
        }
        jdbcTemplate.update(
                "INSERT INTO file_meta (owner_id, study_id, file_usage, s3_key, upload_status) "
                        + "VALUES (?, ?, 'CHAT_IMAGE', 'chat/block-unread.jpg', 'COMPLETED')",
                blockedId, studyId
        );
        Long imageFileId = jdbcTemplate.queryForObject(
                "SELECT id FROM file_meta WHERE s3_key = 'chat/block-unread.jpg'", Long.class
        );

        insertText(blockedId, "blocked-text");
        jdbcTemplate.update(
                "INSERT INTO chat_message (study_id, sender_id, message_type, image_file_id, client_message_id) "
                        + "VALUES (?, ?, 'IMAGE', ?, 'blocked-image')",
                studyId, blockedId, imageFileId
        );
        insertText(otherId, "other-text");
        insertText(viewerId, "viewer-text");
        jdbcTemplate.update(
                "INSERT INTO chat_message (study_id, message_type, content) VALUES (?, 'SYSTEM', '일정 변경')",
                studyId
        );
    }

    @Test
    void 차단_전에는_본인_메시지만_빼고_모두_센다() {
        assertThat(studyDetailQueryRepository.countUnreadChat(studyId, viewerId)).isEqualTo(4);
        assertThat(myStudyUnread(viewerId)).isEqualTo(4);
        assertThat(chatUnread(viewerId)).isEqualTo(4);
    }

    @Test
    void 차단한_회원이_보낸_TEXT와_IMAGE는_스터디_상세와_내_스터디_목록에서_빠지고_SYSTEM은_남는다() {
        block(viewerId, blockedId);

        // other TEXT 1 + SYSTEM 1
        assertThat(studyDetailQueryRepository.countUnreadChat(studyId, viewerId)).isEqualTo(2);
        assertThat(myStudyUnread(viewerId)).isEqualTo(2);
        assertThat(chatUnread(viewerId)).isEqualTo(2);
    }

    @Test
    void 차단당한_쪽과_제3자의_수는_바뀌지_않는다() {
        long blockedBefore = studyDetailQueryRepository.countUnreadChat(studyId, blockedId);
        long otherBefore = studyDetailQueryRepository.countUnreadChat(studyId, otherId);

        block(viewerId, blockedId);

        assertThat(studyDetailQueryRepository.countUnreadChat(studyId, blockedId)).isEqualTo(blockedBefore);
        assertThat(studyDetailQueryRepository.countUnreadChat(studyId, otherId)).isEqualTo(otherBefore);
        assertThat(myStudyUnread(blockedId)).isEqualTo(blockedBefore);
        assertThat(myStudyUnread(otherId)).isEqualTo(otherBefore);
    }

    @Test
    void 차단을_해제하면_다시_센다() {
        block(viewerId, blockedId);
        jdbcTemplate.update(
                "DELETE FROM member_block WHERE blocker_id = ? AND blocked_id = ?", viewerId, blockedId
        );

        assertThat(studyDetailQueryRepository.countUnreadChat(studyId, viewerId)).isEqualTo(4);
        assertThat(myStudyUnread(viewerId)).isEqualTo(4);
    }

    @Test
    void 발신자를_차단한_회원_id는_실시간_필터_대상으로_조회된다() {
        block(viewerId, blockedId);

        assertThat(chatMessageRepository.findBlockerIdsOfSender(blockedId)).containsExactly(viewerId);
        assertThat(chatMessageRepository.findBlockerIdsOfSender(otherId)).isEmpty();
    }

    private long myStudyUnread(Long memberId) {
        return studyRepository.findMemberStudies(memberId, "ALL", PageRequest.of(0, 10))
                .getContent()
                .stream()
                .filter(row -> row.getStudyId().equals(studyId))
                .findFirst()
                .orElseThrow()
                .getUnreadChatCount();
    }

    private long chatUnread(Long memberId) {
        return chatMessageRepository.countUnreadExcludingSender(studyId, memberId, null);
    }

    private void block(Long blocker, Long blocked) {
        jdbcTemplate.update(
                "INSERT INTO member_block (blocker_id, blocked_id) VALUES (?, ?)", blocker, blocked
        );
    }

    private void insertText(Long senderId, String clientMessageId) {
        jdbcTemplate.update(
                "INSERT INTO chat_message (study_id, sender_id, message_type, content, client_message_id) "
                        + "VALUES (?, ?, 'TEXT', '본문', ?)",
                studyId, senderId, clientMessageId
        );
    }

    private Long insertMember(String email, String nickname) {
        jdbcTemplate.update(
                "INSERT INTO member (email, nickname, age_group_public_agreed, "
                        + "service_notification_agreed, ad_notification_agreed) "
                        + "VALUES (?, ?, false, true, false)",
                email, nickname
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM member WHERE email = ?", Long.class, email
        );
    }
}
