package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.member.entity.FcmToken;
import com.ssafy.ssabangpalbang.member.repository.FcmTokenRepository;
import com.ssafy.ssabangpalbang.moderation.service.ModerationNotifier.ModerationPushRequestedEvent;
import com.ssafy.ssabangpalbang.notification.fcm.FcmPushGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

/** 판정·제재 알림 FCM. 판정이 롤백되면 보내지 않는다. 실패는 로그만 남기고 판정 결과에 영향을 주지 않는다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ModerationPushListener {

    private final FcmTokenRepository fcmTokenRepository;
    private final FcmPushGateway fcmPushGateway;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendAfterCommit(ModerationPushRequestedEvent event) {
        if (!event.serviceNotificationAgreed() || !fcmPushGateway.isReady()) {
            return;
        }
        Map<String, String> data = Map.of(
                "notificationType", event.type(),
                "notificationId", event.notificationId().toString()
        );
        try {
            for (FcmToken token : fcmTokenRepository.findAllByMemberId(event.recipientId())) {
                try {
                    fcmPushGateway.sendNotification(token.getToken(), event.title(), event.body(), data);
                } catch (RuntimeException exception) {
                    log.warn("운영 조치 FCM 전송에 실패했습니다. notificationId={}, recipientId={}, deviceId={}, reason=provider_rejected",
                            event.notificationId(), event.recipientId(), token.getDeviceId(), exception);
                }
            }
        } catch (RuntimeException exception) {
            log.warn("운영 조치 FCM 후처리에 실패했습니다. notificationId={}, recipientId={}, reason=internal_error",
                    event.notificationId(), event.recipientId(), exception);
        }
    }
}
