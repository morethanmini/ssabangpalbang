package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.dto.response.PublicProfileFollowingResponse;
import com.ssafy.ssabangpalbang.member.repository.FollowRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.member.repository.PublicProfileFollowingRow;
import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import com.ssafy.ssabangpalbang.moderation.service.MemberBlockService;
import com.ssafy.ssabangpalbang.notification.entity.Notification;
import com.ssafy.ssabangpalbang.notification.repository.NotificationRepository;
import com.ssafy.ssabangpalbang.notification.service.NotificationVisibility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * BE-034(S15P31F104-147) 차단 반영을 실제 PostgreSQL에서 확인한다.
 * 쪽지 저장 직전 재확인(FOR SHARE), 알림 숨김 조회, 프로필 팔로잉 역방향 차단.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class MemberMessageBlockPostgresTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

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
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired MemberMessageWriter memberMessageWriter;
    @Autowired MemberBlockService memberBlockService;
    @Autowired MemberBlockRepository memberBlockRepository;
    @Autowired FollowRepository followRepository;
    @Autowired NotificationRepository notificationRepository;
    @Autowired NotificationVisibility notificationVisibility;
    @Autowired MemberRepository memberRepository;

    private Long aId;
    private Long bId;
    private Long cId;

    @BeforeEach
    void setUp() {
        for (String table : List.of("member_block", "follow", "notification", "member")) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        aId = insertMember("a@example.com", "보내는사람");
        bId = insertMember("b@example.com", "받는사람");
        cId = insertMember("c@example.com", "제삼자");
    }

    @Test
    void 사전_검사_뒤_차단이_커밋되면_쪽지가_저장되지_않는다() {
        follow(aId, bId);
        int before = countNotifications();
        // 서비스의 팔로우 검사는 통과했다고 보고, 그 뒤 받는 사람의 차단이 먼저 커밋된다.
        memberBlockService.block(bId, aId);

        assertThatThrownBy(() -> save(aId, bId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_MESSAGE_FOLLOW_REQUIRED);
        assertThat(countNotifications()).isEqualTo(before);
    }

    @Test
    void 팔로우와_차단이_함께_남은_이상_상태면_차단_403이고_저장하지_않는다() {
        follow(aId, bId);
        jdbcTemplate.update("INSERT INTO member_block (blocker_id, blocked_id) VALUES (?, ?)", bId, aId);

        assertThatThrownBy(() -> save(aId, bId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_BLOCKED_RELATION);
        assertThat(countNotifications()).isZero();
    }

    @Test
    void 차단이_없으면_저장_직전_재확인을_통과해_한_건_저장한다() {
        follow(aId, bId);

        Notification saved = save(aId, bId);

        assertThat(saved.getId()).isNotNull();
        assertThat(countNotifications()).isEqualTo(1);
    }

    @Test
    void 팔로우_잠금을_잡은_쪽지가_먼저_커밋되고_차단은_뒤에_진행된다() throws Exception {
        follow(aId, bId);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            Future<?> messageTx = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                assertThat(followRepository.findForShare(aId, bId)).isPresent();
                locked.countDown();
                await(release);
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            // 공유 잠금끼리는 막지 않는다(FOR UPDATE가 아니라 FOR SHARE인지 확인).
            Future<Boolean> otherShare = executor.submit(() -> transactionTemplate.execute(
                    status -> followRepository.findForShare(aId, bId).isPresent()
            ));
            assertThat(otherShare.get(5, TimeUnit.SECONDS)).isTrue();

            Future<Boolean> block = executor.submit(() -> memberBlockService.block(bId, aId));
            assertThatThrownBy(() -> block.get(2, TimeUnit.SECONDS))
                    .isInstanceOf(TimeoutException.class);

            release.countDown();
            messageTx.get(10, TimeUnit.SECONDS);
            assertThat(block.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM follow", Integer.class)).isZero();
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void 차단한_발신자의_쪽지와_팔로우_알림을_목록과_미읽음_수에서_뺀다() {
        insertNotification(bId, aId, "MESSAGE", false);
        insertNotification(bId, aId, "MESSAGE", true);
        insertNotification(bId, aId, "MEMBER_FOLLOWED", false);
        Long system = insertNotification(bId, null, "SYSTEM_NOTICE", false);
        Long study = insertNotification(bId, aId, "STUDY_APPLICATION_SUBMITTED", true);
        Long fromOther = insertNotification(bId, cId, "MESSAGE", true);
        memberBlockService.block(bId, aId);

        assertThat(page(bId)).extracting(Notification::getId)
                .containsExactlyInAnyOrder(system, study, fromOther);
        assertThat(notificationVisibility.countVisibleUnread(bId)).isEqualTo(1L);

        // 차단을 풀면 데이터 변경 없이 다시 보인다.
        memberBlockService.unblock(bId, aId);
        assertThat(page(bId)).hasSize(6);
        assertThat(notificationVisibility.countVisibleUnread(bId)).isEqualTo(3L);
    }

    @Test
    void 차단_목록이_비면_기존_결과와_같고_나를_차단한_사람의_쪽지는_그대로_보인다() {
        Long fromB = insertNotification(aId, bId, "MESSAGE", false);
        insertNotification(aId, null, "SYSTEM_NOTICE", false);
        // B가 A를 차단했다. A의 알림함에서 B의 쪽지는 숨기지 않는다.
        memberBlockService.block(bId, aId);

        assertThat(notificationVisibility.hiddenActorIds(aId)).containsExactly(0L);
        assertThat(page(aId)).extracting(Notification::getId).contains(fromB).hasSize(2);
        assertThat(notificationVisibility.countVisibleUnread(aId))
                .isEqualTo(notificationRepository.countByRecipientIdAndIsReadFalse(aId))
                .isEqualTo(2L);
    }

    @Test
    void 나를_차단한_회원은_팔로잉_목록에_남지만_팔로우와_쪽지가_불가로_보인다() {
        Long viewerId = insertMember("viewer@example.com", "조회자");
        follow(aId, bId);
        follow(aId, cId);
        memberBlockService.block(bId, viewerId);

        List<PublicProfileFollowingResponse> rows = memberRepository
                .findPublicProfileFollowings(viewerId, aId, PageRequest.of(0, 20))
                .map(row -> PublicProfileFollowingResponse.from(row, viewerId))
                .getContent();
        List<PublicProfileFollowingRow> raw = memberRepository
                .findPublicProfileFollowings(viewerId, aId, PageRequest.of(0, 20))
                .getContent();

        assertThat(rows).hasSize(2);
        assertThat(raw).extracting(PublicProfileFollowingRow::getMemberId, PublicProfileFollowingRow::getBlockedViewer)
                .containsExactlyInAnyOrder(
                        tuple(bId, true),
                        tuple(cId, false)
                );
        PublicProfileFollowingResponse blockedMe = rows.stream()
                .filter(row -> row.memberId().equals(bId)).findFirst().orElseThrow();
        assertThat(blockedMe.canFollow()).isFalse();
        assertThat(blockedMe.canSendMessage()).isFalse();
        PublicProfileFollowingResponse normal = rows.stream()
                .filter(row -> row.memberId().equals(cId)).findFirst().orElseThrow();
        assertThat(normal.canFollow()).isTrue();
        assertThat(memberRepository.countPublicProfileFollowings(aId)).isEqualTo(2L);
    }

    private Notification save(Long senderId, Long recipientId) {
        return memberMessageWriter.save(
                senderId,
                recipientId,
                false,
                "새로운 메시지가 도착했어요",
                "본문",
                "member-message:" + senderId + ":" + UUID.randomUUID(),
                OffsetDateTime.now(SEOUL)
        );
    }

    private List<Notification> page(Long recipientId) {
        return notificationRepository.findSnapshotPage(
                recipientId,
                Long.MAX_VALUE,
                OffsetDateTime.now(SEOUL),
                false,
                null,
                null,
                null,
                notificationVisibility.hiddenActorIds(recipientId),
                PageRequest.of(0, 20)
        );
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void follow(Long followerId, Long followingId) {
        jdbcTemplate.update(
                "INSERT INTO follow (follower_id, following_id) VALUES (?, ?)",
                followerId,
                followingId
        );
    }

    private int countNotifications() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM notification", Integer.class);
    }

    private Long insertNotification(Long recipientId, Long actorId, String type, boolean isRead) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO notification (
                    recipient_id, actor_id, category, type, title, body, is_read, read_at, idempotency_key
                )
                VALUES (?, ?, 'SYSTEM', ?, '제목', '본문', ?, CASE WHEN ? THEN now() END, gen_random_uuid()::text)
                RETURNING id
                """, Long.class, recipientId, actorId, type, isRead, isRead);
    }

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }
}
