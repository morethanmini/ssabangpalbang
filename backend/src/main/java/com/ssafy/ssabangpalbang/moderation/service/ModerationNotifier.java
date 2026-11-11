package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.notification.entity.Notification;
import com.ssafy.ssabangpalbang.notification.entity.NotificationCategory;
import com.ssafy.ssabangpalbang.notification.repository.NotificationCommandRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 신고 판정·제재 안내(PM-009 통지, PM-010). {@code SYSTEM} 분류 앱 알림을 남기고 커밋 뒤 FCM을 보낸다.
 * 이동할 화면이 없어 targetScreen은 비운다. 신고자 신원·신고 설명은 대상 회원 알림에 넣지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ModerationNotifier {

    static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final NotificationCommandRepository notifications;
    private final MemberRepository members;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    /** 같은 키로 다시 부르면 아무것도 하지 않는다(insertIfAbsent). */
    public void send(Long recipientId, String type, String title, String body, String idempotencyKey) {
        notifications.insertIfAbsent(Notification.create(
                        recipientId, null, NotificationCategory.SYSTEM, type, null, null, null,
                        title, body, idempotencyKey, OffsetDateTime.now(clock.withZone(SEOUL))))
                .ifPresent(notificationId -> events.publishEvent(new ModerationPushRequestedEvent(
                        notificationId,
                        recipientId,
                        type,
                        title,
                        body,
                        members.findById(recipientId).map(Member::isServiceNotificationAgreed).orElse(false)
                )));
    }

    static String targetLabel(ContentReportTargetType type) {
        return switch (type) {
            case POST -> "게시글";
            case COMMENT -> "댓글";
            case CHAT_MESSAGE -> "채팅 메시지";
            case MEMBER_REVIEW -> "스터디원 평가";
            case APARTMENT_REVIEW -> "아파트 리뷰";
            case AI_REPORT -> "AI 리포트";
            case CHATBOT_ANSWER -> "챗봇 답변";
            case MESSAGE -> "쪽지";
            case PRESALE_CAMPAIGN -> "광고";
            case PARTNER_PROFILE -> "제휴 업체";
            case PROPERTY_LISTING -> "매물";
        };
    }

    /** "사유: 욕설·비방 - 설명" 한 줄. 설명이 없으면 분류만. */
    static String reasonLine(ContentReportReason reason, String publicReason) {
        String label = switch (reason) {
            case ABUSE -> "욕설·비방";
            case SPAM -> "스팸·홍보";
            case SEXUAL_ILLEGAL -> "음란·불법";
            case IMPERSONATION -> "사칭";
            case PRIVACY -> "개인정보 노출";
            case MISINFORMATION -> "허위 정보";
            case OTHER -> "기타 운영 정책 위반";
        };
        return "사유: " + label + (publicReason == null ? "" : " - " + publicReason);
    }

    public record ModerationPushRequestedEvent(
            Long notificationId,
            Long recipientId,
            String type,
            String title,
            String body,
            boolean serviceNotificationAgreed
    ) {
    }
}
