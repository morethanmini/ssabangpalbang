package com.ssafy.ssabangpalbang.chat.config;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.security.Principal;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * STOMP 세션 id와 그 세션을 연 회원 id를 잇는다(BE-035).
 *
 * <p>simple broker가 구독자마다 만드는 MESSAGE에는 세션 id만 있고 회원 정보가 없다.
 * CONNECT 인증({@code ChatChannelInterceptor})이 정한 사용자를 CONNECTED 시점에 기록해,
 * {@link ChatBlockedSenderOutboundInterceptor}가 세션별로 차단 정책을 적용할 수 있게 한다.
 * 토큰을 재발급해 다시 연결하면 새 세션 id로 같은 회원이 다시 등록되므로 정책이 그대로 이어진다.</p>
 */
@Component
public class ChatSessionMemberRegistry {

    private final Map<String, Long> memberIdBySessionId = new ConcurrentHashMap<>();

    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        String sessionId = SimpMessageHeaderAccessor.getSessionId(event.getMessage().getHeaders());
        Long memberId = resolveMemberId(event.getUser());
        if (sessionId == null || memberId == null) {
            return;
        }
        memberIdBySessionId.put(sessionId, memberId);
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        if (event.getSessionId() != null) {
            memberIdBySessionId.remove(event.getSessionId());
        }
    }

    public Optional<Long> findMemberId(String sessionId) {
        if (sessionId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(memberIdBySessionId.get(sessionId));
    }

    private Long resolveMemberId(Principal user) {
        if (user instanceof Authentication authentication
                && authentication.getPrincipal() instanceof AuthenticatedMember member) {
            return member.memberId();
        }
        return null;
    }
}
