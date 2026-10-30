package com.ssafy.ssabangpalbang.notification.repository;

import com.ssafy.ssabangpalbang.notification.entity.Notification;
import com.ssafy.ssabangpalbang.notification.entity.NotificationCategory;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class NotificationRepositoryTest {

    private static final Long RECIPIENT_ID = 1L;
    private static final Long OTHER_RECIPIENT_ID = 2L;
    private static final Long BLOCKED_ACTOR_ID = 7L;
    private static final Long OTHER_ACTOR_ID = 8L;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void 스냅샷_읽음상태로_미읽음_최신순_다음_읽음_최신순을_페이지_조회한다() {
        OffsetDateTime snapshotAt = OffsetDateTime.parse(
                "2026-08-03T10:00:00+09:00"
        );
        Notification unreadTieOlderId = persistNotification(
                RECIPIENT_ID,
                false,
                null,
                "unread-tie-older-id",
                OffsetDateTime.parse("2026-08-01T08:00:00+09:00")
        );
        Notification unreadTieNewerId = persistNotification(
                RECIPIENT_ID,
                false,
                null,
                "unread-tie-newer-id",
                OffsetDateTime.parse("2026-08-01T08:00:00+09:00")
        );
        Notification unreadNewest = persistNotification(
                RECIPIENT_ID,
                false,
                null,
                "unread-newest",
                OffsetDateTime.parse("2026-08-02T09:00:00+09:00")
        );
        Notification readAfterSnapshot = persistNotification(
                RECIPIENT_ID,
                true,
                snapshotAt.plusMinutes(1),
                "read-after-snapshot",
                OffsetDateTime.parse("2026-08-02T10:30:00+09:00")
        );
        Notification readNewest = persistNotification(
                RECIPIENT_ID,
                true,
                snapshotAt.minusDays(1),
                "read-newest",
                OffsetDateTime.parse("2026-08-02T11:00:00+09:00")
        );
        Notification readOlder = persistNotification(
                RECIPIENT_ID,
                true,
                snapshotAt.minusDays(1),
                "read-older",
                OffsetDateTime.parse("2026-07-31T11:00:00+09:00")
        );
        persistNotification(
                OTHER_RECIPIENT_ID,
                false,
                null,
                "other-recipient",
                OffsetDateTime.parse("2026-08-03T12:00:00+09:00")
        );
        entityManager.flush();
        long snapshotMaxId = readOlder.getId();
        Notification insertedLater = persistNotification(
                RECIPIENT_ID,
                false,
                null,
                "inserted-later",
                OffsetDateTime.parse("2026-08-03T13:00:00+09:00")
        );
        entityManager.flush();

        List<Notification> firstPage = notificationRepository.findSnapshotPage(
                RECIPIENT_ID,
                snapshotMaxId,
                snapshotAt,
                false,
                null,
                null,
                null,
                List.of(0L),
                PageRequest.of(0, 3)
        );
        Notification lastFirstPage = firstPage.get(firstPage.size() - 1);
        List<Notification> secondPage = notificationRepository.findSnapshotPage(
                RECIPIENT_ID,
                snapshotMaxId,
                snapshotAt,
                false,
                true,
                lastFirstPage.getSentAt(),
                lastFirstPage.getId(),
                List.of(0L),
                PageRequest.of(0, 10)
        );

        assertThat(firstPage).extracting(Notification::getId).containsExactly(
                readAfterSnapshot.getId(),
                unreadNewest.getId(),
                unreadTieNewerId.getId()
        );
        assertThat(secondPage).extracting(Notification::getId).containsExactly(
                unreadTieOlderId.getId(),
                readNewest.getId(),
                readOlder.getId()
        );
        assertThat(firstPage).allMatch(
                notification -> !notification.getId().equals(insertedLater.getId())
        );
        assertThat(secondPage).allMatch(
                notification -> !notification.getId().equals(insertedLater.getId())
        );
    }

    @Test
    void 수신자의_미읽음_알림만_일괄_읽음_처리하고_기존_읽음_시각을_유지한다() {
        OffsetDateTime firstReadAt = OffsetDateTime.of(
                2026,
                7,
                22,
                9,
                0,
                0,
                0,
                ZoneOffset.ofHours(9)
        );
        OffsetDateTime readAllAt = OffsetDateTime.of(
                2026,
                7,
                22,
                10,
                30,
                0,
                0,
                ZoneOffset.ofHours(9)
        );
        Notification unread = persistNotification(
                RECIPIENT_ID,
                false,
                null,
                "recipient-unread"
        );
        Notification alreadyRead = persistNotification(
                RECIPIENT_ID,
                true,
                firstReadAt,
                "recipient-read"
        );
        Notification otherMemberUnread = persistNotification(
                OTHER_RECIPIENT_ID,
                false,
                null,
                "other-unread"
        );
        entityManager.flush();

        int updatedCount = notificationRepository.markAllAsReadByRecipientId(
                RECIPIENT_ID,
                readAllAt
        );
        entityManager.flush();
        entityManager.clear();

        Notification updatedUnread = entityManager.find(Notification.class, unread.getId());
        Notification unchangedRead = entityManager.find(Notification.class, alreadyRead.getId());
        Notification unchangedOther = entityManager.find(
                Notification.class,
                otherMemberUnread.getId()
        );

        assertThat(updatedCount).isEqualTo(1);
        assertThat(updatedUnread.isRead()).isTrue();
        assertThat(updatedUnread.getReadAt()).isEqualTo(readAllAt);
        assertThat(unchangedRead.isRead()).isTrue();
        assertThat(unchangedRead.getReadAt()).isEqualTo(firstReadAt);
        assertThat(unchangedOther.isRead()).isFalse();
        assertThat(unchangedOther.getReadAt()).isNull();
        assertThat(notificationRepository.countByRecipientIdAndIsReadFalse(RECIPIENT_ID))
                .isZero();
    }

    @Test
    void 쪽지_idempotencyKey로_저장된_알림을_다시_조회한다() {
        OffsetDateTime sentAt = OffsetDateTime.parse(
                "2026-07-25T11:00:00+09:00"
        );
        String idempotencyKey =
                "member-message:1:8e70e108-7c81-477a-bb55-a9f334fb5e67";
        Notification saved = notificationRepository.saveAndFlush(
                Notification.message(
                        12L,
                        1L,
                        "새로운 메시지가 도착했어요",
                        "다음 임장도 같이 참여해요!",
                        idempotencyKey,
                        sentAt
                )
        );
        entityManager.clear();

        Notification found = notificationRepository
                .findByIdempotencyKey(idempotencyKey)
                .orElseThrow();

        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getRecipientId()).isEqualTo(12L);
        assertThat(found.getActorId()).isEqualTo(1L);
        assertThat(found.getCategory())
                .isEqualTo(NotificationCategory.MESSAGE);
        assertThat(found.getType()).isEqualTo("MESSAGE");
        assertThat(found.getTargetScreen()).isEqualTo("MEMBER_PROFILE");
        assertThat(found.getTargetId()).isEqualTo(1L);
        assertThat(found.getTargetSubId()).isNull();
        assertThat(found.getBody()).isEqualTo("다음 임장도 같이 참여해요!");
        assertThat(found.getSentAt()).isEqualTo(sentAt);
    }

    @Test
    void 차단한_발신자의_쪽지와_팔로우_알림을_목록과_미읽음_수에서_뺀다() {
        HiddenFixture fixture = persistHiddenFixture();

        List<Notification> page = snapshotPage(List.of(BLOCKED_ACTOR_ID));

        assertThat(page).extracting(Notification::getId).containsExactlyInAnyOrder(
                fixture.systemUnread().getId(),
                fixture.studyFromBlocked().getId(),
                fixture.messageFromOther().getId()
        );
        assertThat(notificationRepository.countVisibleUnread(
                RECIPIENT_ID,
                List.of(BLOCKED_ACTOR_ID)
        )).isEqualTo(1L);
    }

    @Test
    void 차단_목록이_비면_기존_결과와_같다() {
        persistHiddenFixture();

        assertThat(snapshotPage(List.of(0L))).hasSize(6);
        assertThat(notificationRepository.countVisibleUnread(RECIPIENT_ID, List.of(0L)))
                .isEqualTo(notificationRepository.countByRecipientIdAndIsReadFalse(RECIPIENT_ID))
                .isEqualTo(3L);
    }

    @Test
    void actor가_없는_알림과_스터디_알림은_차단과_무관하게_보인다() {
        HiddenFixture fixture = persistHiddenFixture();

        List<Notification> page = snapshotPage(List.of(BLOCKED_ACTOR_ID, 99L));

        assertThat(page).extracting(Notification::getId).contains(
                fixture.systemUnread().getId(),
                fixture.studyFromBlocked().getId()
        );
    }

    private List<Notification> snapshotPage(List<Long> hiddenActorIds) {
        return notificationRepository.findSnapshotPage(
                RECIPIENT_ID,
                Long.MAX_VALUE,
                OffsetDateTime.parse("2026-08-03T10:00:00+09:00"),
                false,
                null,
                null,
                null,
                hiddenActorIds,
                PageRequest.of(0, 20)
        );
    }

    /** 스펙 Matrix "기존 알림 숨김": 차단한 회원의 MESSAGE 2(1 미읽음)·MEMBER_FOLLOWED 1(미읽음), 다른 알림 3(1 미읽음). */
    private HiddenFixture persistHiddenFixture() {
        persistTyped(BLOCKED_ACTOR_ID, NotificationCategory.MESSAGE, "MESSAGE", false, "hidden-message-unread");
        persistTyped(BLOCKED_ACTOR_ID, NotificationCategory.MESSAGE, "MESSAGE", true, "hidden-message-read");
        persistTyped(BLOCKED_ACTOR_ID, NotificationCategory.SYSTEM, "MEMBER_FOLLOWED", false, "hidden-follow");
        Notification systemUnread = persistTyped(
                null, NotificationCategory.SYSTEM, "SYSTEM_NOTICE", false, "system-unread"
        );
        Notification studyFromBlocked = persistTyped(
                BLOCKED_ACTOR_ID, NotificationCategory.STUDY, "STUDY_APPLICATION_SUBMITTED", true, "study-from-blocked"
        );
        Notification messageFromOther = persistTyped(
                OTHER_ACTOR_ID, NotificationCategory.MESSAGE, "MESSAGE", true, "message-from-other"
        );
        entityManager.flush();
        return new HiddenFixture(systemUnread, studyFromBlocked, messageFromOther);
    }

    private Notification persistTyped(
            Long actorId,
            NotificationCategory category,
            String type,
            boolean isRead,
            String idempotencyKey
    ) {
        Notification notification = persistNotification(
                RECIPIENT_ID,
                isRead,
                isRead ? OffsetDateTime.parse("2026-08-01T10:00:00+09:00") : null,
                idempotencyKey,
                OffsetDateTime.parse("2026-08-01T09:00:00+09:00")
        );
        ReflectionTestUtils.setField(notification, "actorId", actorId);
        ReflectionTestUtils.setField(notification, "category", category);
        ReflectionTestUtils.setField(notification, "type", type);
        return notification;
    }

    private record HiddenFixture(
            Notification systemUnread,
            Notification studyFromBlocked,
            Notification messageFromOther
    ) {
    }

    private Notification persistNotification(
            Long recipientId,
            boolean isRead,
            OffsetDateTime readAt,
            String idempotencyKey
    ) {
        return persistNotification(
                recipientId,
                isRead,
                readAt,
                idempotencyKey,
                OffsetDateTime.now(ZoneOffset.ofHours(9))
        );
    }

    private Notification persistNotification(
            Long recipientId,
            boolean isRead,
            OffsetDateTime readAt,
            String idempotencyKey,
            OffsetDateTime sentAt
    ) {
        Notification notification = newNotification();
        ReflectionTestUtils.setField(notification, "recipientId", recipientId);
        ReflectionTestUtils.setField(notification, "category", NotificationCategory.SYSTEM);
        ReflectionTestUtils.setField(notification, "type", "SYSTEM_NOTICE");
        ReflectionTestUtils.setField(notification, "title", "알림 제목");
        ReflectionTestUtils.setField(notification, "body", "알림 내용");
        ReflectionTestUtils.setField(notification, "isRead", isRead);
        ReflectionTestUtils.setField(notification, "readAt", readAt);
        ReflectionTestUtils.setField(notification, "idempotencyKey", idempotencyKey);
        ReflectionTestUtils.setField(notification, "sentAt", sentAt);
        entityManager.persist(notification);
        return notification;
    }

    private Notification newNotification() {
        try {
            Constructor<Notification> constructor = Notification.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
