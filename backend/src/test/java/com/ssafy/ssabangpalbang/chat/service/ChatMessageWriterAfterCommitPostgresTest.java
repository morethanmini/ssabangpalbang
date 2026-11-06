package com.ssafy.ssabangpalbang.chat.service;

import com.ssafy.ssabangpalbang.chat.dto.ChatMessageBroadcastResponse;
import com.ssafy.ssabangpalbang.chat.dto.ChatSenderResponse;
import com.ssafy.ssabangpalbang.chat.event.ChatMessageBroadcastEvent;
import com.ssafy.ssabangpalbang.chat.event.ChatMessagePushRequestedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BE-035 "메시지 저장 롤백 시 이벤트 발행 방지"를 실제 트랜잭션·PostgreSQL 제약으로 확인한다.
 *
 * <p>테스트 트랜잭션을 끄고(NOT_SUPPORTED) {@link ChatMessageWriter}의 REQUIRES_NEW 트랜잭션이
 * 실제로 커밋·롤백되게 한다. 커밋되면 AFTER_COMMIT 리스너가 브로드캐스트·푸시 이벤트를 한 번씩 받고,
 * (sender_id, client_message_id) 유일성 위반으로 롤백되면 아무 이벤트도 받지 않는다.
 * 발신자를 차단한 회원 id는 같은 트랜잭션에서 계산돼 이벤트에 실린다.</p>
 */
@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ChatMessageWriter.class, ChatMessageWriterAfterCommitPostgresTest.RecorderConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
class ChatMessageWriterAfterCommitPostgresTest {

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

    @TestConfiguration
    static class RecorderConfig {
        @Bean
        AfterCommitRecorder afterCommitRecorder() {
            return new AfterCommitRecorder();
        }
    }

    static class AfterCommitRecorder {
        final List<ChatMessageBroadcastEvent> broadcasts = new CopyOnWriteArrayList<>();
        final List<ChatMessagePushRequestedEvent> pushes = new CopyOnWriteArrayList<>();

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        public void onBroadcast(ChatMessageBroadcastEvent event) {
            broadcasts.add(event);
        }

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        public void onPush(ChatMessagePushRequestedEvent event) {
            pushes.add(event);
        }

        void clear() {
            broadcasts.clear();
            pushes.clear();
        }
    }

    @Autowired
    private ChatMessageWriter chatMessageWriter;

    @Autowired
    private AfterCommitRecorder recorder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String suffix;
    private Long studyId;
    private Long senderId;
    private Long blockerId;
    private ChatSenderResponse sender;

    @BeforeEach
    void setUp() {
        recorder.clear();
        suffix = UUID.randomUUID().toString().substring(0, 8);
        jdbcTemplate.update(
                "INSERT INTO apartment (complex_code, name, longitude, latitude) VALUES (?, '아파트', 127.0, 37.5)",
                "AC-" + suffix
        );
        Long apartmentId = jdbcTemplate.queryForObject(
                "SELECT id FROM apartment WHERE complex_code = ?", Long.class, "AC-" + suffix
        );
        senderId = insertMember("sender-" + suffix);
        blockerId = insertMember("blocker-" + suffix);
        jdbcTemplate.update(
                "INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, 'goal', 5)",
                apartmentId, senderId
        );
        studyId = jdbcTemplate.queryForObject(
                "SELECT id FROM study WHERE apartment_id = ?", Long.class, apartmentId
        );
        jdbcTemplate.update(
                "INSERT INTO member_block (blocker_id, blocked_id) VALUES (?, ?)", blockerId, senderId
        );
        sender = new ChatSenderResponse(senderId, "보낸이", "PALBANG");
    }

    @Test
    void 저장이_커밋되면_AFTER_COMMIT에서_브로드캐스트와_푸시_이벤트를_한_번씩_받고_차단자가_실린다() {
        chatMessageWriter.saveText(studyId, senderId, "본문", "commit-" + suffix, sender);

        assertThat(recorder.broadcasts).hasSize(1);
        assertThat(recorder.broadcasts.get(0).hiddenFromMemberIds()).containsExactly(blockerId);
        assertThat(recorder.pushes).hasSize(1);
    }

    @Test
    void 저장이_유일성_위반으로_롤백되면_어떤_이벤트도_발행되지_않는다() {
        chatMessageWriter.saveText(studyId, senderId, "본문", "dup-" + suffix, sender);
        recorder.clear();

        assertThatThrownBy(() ->
                chatMessageWriter.saveText(studyId, senderId, "재전송", "dup-" + suffix, sender)
        ).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(recorder.broadcasts).isEmpty();
        assertThat(recorder.pushes).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_message WHERE client_message_id = ?", Long.class, "dup-" + suffix
        )).isEqualTo(1L);
    }

    @Test
    void 트랜잭션_안에서_이벤트를_발행했어도_롤백되면_AFTER_COMMIT_리스너는_실행되지_않는다() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.executeWithoutResult(status -> {
            eventPublisher.publishEvent(new ChatMessageBroadcastEvent(
                    new ChatMessageBroadcastResponse(
                            1L, studyId, "TEXT", "본문", null, sender,
                            OffsetDateTime.now(), false, null
                    ),
                    Set.of(blockerId)
            ));
            status.setRollbackOnly();
        });

        assertThat(recorder.broadcasts).isEmpty();
        assertThat(recorder.pushes).isEmpty();
    }

    @Test
    void SYSTEM_메시지는_차단자_없이_모두에게_발행된다() {
        chatMessageWriter.saveSystem(studyId, "일정이 변경되었어요.");

        assertThat(recorder.broadcasts).hasSize(1);
        assertThat(recorder.broadcasts.get(0).hiddenFromMemberIds()).isEmpty();
        assertThat(recorder.pushes).isEmpty();
    }

    private Long insertMember(String key) {
        jdbcTemplate.update(
                "INSERT INTO member (email, nickname, age_group_public_agreed, "
                        + "service_notification_agreed, ad_notification_agreed) "
                        + "VALUES (?, ?, false, true, false)",
                key + "@example.com", key
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM member WHERE email = ?", Long.class, key + "@example.com"
        );
    }
}
