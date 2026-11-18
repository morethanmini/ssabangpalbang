package com.ssafy.ssabangpalbang.admin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 관리자 웹 세션·로그인 잠금 설정(BE-071). 값은 팀 합의 전 제안값이라 환경변수로 바꿀 수 있게 둔다
 * (예: {@code SSABANGPALBANG_ADMIN_SESSION_IDLE_TIMEOUT=15m}).
 *
 * @param idleTimeout       요청이 없으면 세션이 끝나는 시간
 * @param absoluteTimeout   요청이 계속 있어도 로그인 후 이 시간이 지나면 세션이 끝난다
 * @param maxLoginFailures  같은 아이디로 연속 실패하면 잠그는 횟수
 * @param loginLockDuration 잠금 유지 시간
 */
@ConfigurationProperties(prefix = "ssabangpalbang.admin.session")
public record AdminSessionProperties(
        @DefaultValue("30m") Duration idleTimeout,
        @DefaultValue("8h") Duration absoluteTimeout,
        @DefaultValue("5") int maxLoginFailures,
        @DefaultValue("15m") Duration loginLockDuration
) {
}
