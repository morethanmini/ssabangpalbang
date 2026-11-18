package com.ssafy.ssabangpalbang.member.event;

import com.ssafy.ssabangpalbang.member.entity.FcmToken;
import com.ssafy.ssabangpalbang.member.repository.FcmTokenRepository;
import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import com.ssafy.ssabangpalbang.notification.fcm.FcmPushGateway;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class MemberMessagePushListener {

    private static final Logger log = LoggerFactory.getLogger(
            MemberMessagePushListener.class
    );

    private final FcmTokenRepository fcmTokenRepository;
    private final FcmPushGateway fcmPushGateway;
    private final MemberBlockRepository memberBlockRepository;

    /** BE-034: 쪽지 커밋 뒤 푸시 전에 어느 쪽이든 차단했으면 FCM을 보내지 않는다(쪽지 행은 남는다). */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendAfterCommit(MemberMessagePushRequestedEvent event) {
        if (!event.serviceNotificationAgreed() || !fcmPushGateway.isReady()) {
            return;
        }

        try {
            if (memberBlockRepository.existsEither(
                    event.recipientId(),
                    event.senderId()
            )) {
                log.info(
                        "차단 관계라 쪽지 FCM을 건너뜁니다. "
                                + "notificationId={}, reason=blocked_relation",
                        event.notificationId()
                );
                return;
            }
            List<FcmToken> tokens = fcmTokenRepository.findAllByMemberId(
                    event.recipientId()
            );
            Map<String, String> data = Map.of(
                    "notificationType", "MESSAGE",
                    "targetScreen", "MEMBER_PROFILE",
                    "targetId", event.senderId().toString(),
                    "notificationId", event.notificationId().toString()
            );
            for (FcmToken token : tokens) {
                send(event, token, data);
            }
        } catch (RuntimeException exception) {
            log.warn(
                    "쪽지 FCM 후처리에 실패했습니다. "
                            + "notificationId={}, recipientId={}, reason=internal_error",
                    event.notificationId(),
                    event.recipientId()
            );
        }
    }

    private void send(
            MemberMessagePushRequestedEvent event,
            FcmToken token,
            Map<String, String> data
    ) {
        try {
            fcmPushGateway.sendNotification(
                    token.getToken(),
                    event.title(),
                    event.body(),
                    data
            );
        } catch (RuntimeException exception) {
            log.warn(
                    "쪽지 FCM 전송에 실패했습니다. "
                            + "notificationId={}, recipientId={}, reason=provider_rejected",
                    event.notificationId(),
                    event.recipientId()
            );
        }
    }
}
