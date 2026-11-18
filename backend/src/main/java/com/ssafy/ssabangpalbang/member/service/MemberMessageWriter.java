package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.event.MemberMessagePushRequestedEvent;
import com.ssafy.ssabangpalbang.member.repository.FollowRepository;
import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import com.ssafy.ssabangpalbang.notification.entity.Notification;
import com.ssafy.ssabangpalbang.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Component
@RequiredArgsConstructor
public class MemberMessageWriter {

    private final NotificationRepository notificationRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final FollowRepository followRepository;
    private final MemberBlockRepository memberBlockRepository;

    /**
     * BE-034: 서비스의 사전 검사와 저장 사이에 차단이 커밋될 수 있어 저장 트랜잭션 안에서 다시 확인한다.
     * 팔로우 행을 공유 잠금으로 읽으므로 결과는 "차단 전 발송" 또는 "거부" 둘 중 하나다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Notification save(
            Long senderId,
            Long recipientId,
            boolean serviceNotificationAgreed,
            String title,
            String content,
            String idempotencyKey,
            OffsetDateTime sentAt
    ) {
        if (followRepository.findForShare(senderId, recipientId).isEmpty()) {
            throw new BusinessException(ErrorCode.MEMBER_MESSAGE_FOLLOW_REQUIRED);
        }
        // 팔로우와 차단이 함께 남은 이상 상태(팔로우·차단 동시 요청 경합) 방어
        if (memberBlockRepository.existsEither(senderId, recipientId)) {
            throw new BusinessException(ErrorCode.MEMBER_BLOCKED_RELATION);
        }

        Notification saved = notificationRepository.saveAndFlush(
                Notification.message(
                        recipientId,
                        senderId,
                        title,
                        content,
                        idempotencyKey,
                        sentAt
                )
        );
        eventPublisher.publishEvent(new MemberMessagePushRequestedEvent(
                saved.getId(),
                recipientId,
                senderId,
                serviceNotificationAgreed,
                title,
                content
        ));
        return saved;
    }
}
