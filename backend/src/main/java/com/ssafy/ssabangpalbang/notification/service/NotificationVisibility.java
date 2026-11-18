package com.ssafy.ssabangpalbang.notification.service;

import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import com.ssafy.ssabangpalbang.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * BE-034 알림 숨김 기준. 내가 차단한 회원이 보낸 {@code MESSAGE}·{@code MEMBER_FOLLOWED}를 조회 시점에 뺀다.
 * 데이터는 바꾸지 않아서 차단을 풀면 다시 보인다. 목록과 모든 안 읽은 수(알림·읽음 응답·홈)가 이 기준 하나를 쓴다.
 */
@Component
@RequiredArgsConstructor
public class NotificationVisibility {

    /** 회원 ID는 1부터라 0은 어떤 actor와도 같지 않다. JPQL NOT IN에 빈 목록을 넘기지 않기 위한 값이다. */
    static final List<Long> NO_HIDDEN_ACTOR = List.of(0L);

    private final MemberBlockRepository memberBlockRepository;
    private final NotificationRepository notificationRepository;

    public List<Long> hiddenActorIds(Long memberId) {
        List<Long> blockedIds = memberBlockRepository.findBlockedIds(memberId);
        return blockedIds.isEmpty() ? NO_HIDDEN_ACTOR : blockedIds;
    }

    public long countVisibleUnread(Long memberId) {
        return countVisibleUnread(memberId, hiddenActorIds(memberId));
    }

    /** 목록 조회처럼 이미 읽은 숨김 목록이 있으면 member_block을 다시 읽지 않고 같은 목록으로 센다. */
    public long countVisibleUnread(Long memberId, List<Long> hiddenActorIds) {
        return notificationRepository.countVisibleUnread(memberId, hiddenActorIds);
    }
}
