package com.ssafy.ssabangpalbang.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.security.JwtAuthenticationEntryPoint;
import com.ssafy.ssabangpalbang.auth.security.PublicEndpointRateLimitFilter;
import com.ssafy.ssabangpalbang.auth.security.WithdrawnMemberAccessFilter;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * BE-017 공통 접근 방어. Spring Security 체인({@link SecurityProperties#DEFAULT_FILTER_ORDER})
 * 앞뒤에 서블릿 필터로 붙여 기존 보안 설정과 컨트롤러 슬라이스 테스트를 건드리지 않는다.
 */
@Configuration
public class AccessGuardConfiguration {

    @Bean
    public FilterRegistrationBean<PublicEndpointRateLimitFilter> publicEndpointRateLimitFilter(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper
    ) {
        FilterRegistrationBean<PublicEndpointRateLimitFilter> registration =
                new FilterRegistrationBean<>(
                        new PublicEndpointRateLimitFilter(redisTemplate, objectMapper)
                );
        registration.addUrlPatterns(
                "/api/v1/auth/login",
                "/api/v1/auth/social-login",
                "/api/v1/auth/signup",
                "/api/v1/auth/social-signup",
                "/api/v1/auth/password-reset/*",
                "/account/delete",
                "/account/delete/social",
                "/api/v1/admin/auth/login"
        );
        registration.setOrder(SecurityProperties.DEFAULT_FILTER_ORDER - 1);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<WithdrawnMemberAccessFilter> withdrawnMemberAccessFilter(
            MemberRepository memberRepository,
            JwtAuthenticationEntryPoint authenticationEntryPoint
    ) {
        FilterRegistrationBean<WithdrawnMemberAccessFilter> registration =
                new FilterRegistrationBean<>(
                        new WithdrawnMemberAccessFilter(
                                memberRepository,
                                authenticationEntryPoint
                        )
                );
        registration.setOrder(SecurityProperties.DEFAULT_FILTER_ORDER + 1);
        return registration;
    }
}
