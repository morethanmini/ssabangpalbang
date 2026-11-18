package com.ssafy.ssabangpalbang.admin.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.security.JwtAuthenticationEntryPoint;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

import java.nio.charset.StandardCharsets;

/**
 * {@code /api/v1/admin/**} 전용 보안 체인(BE-071). 앱 JWT 체인보다 먼저 적용해 앱 토큰으로는 관리자 API를 못 쓴다.
 *
 * <p>권한은 경로로 정한다 — {@code /api/v1/admin/{community|bm|apartment|review|ai-ops}/**}는 같은 이름의 권한이
 * 있어야 하고({@link AdminPermission}), 그 밖의 관리자 경로는 모두 거부한다. 관리자 API를 새로 만들 때 컨트롤러에
 * 권한 코드를 따로 붙이지 않고 이 경로 규칙에 맞추면 된다.
 */
@Configuration
@EnableConfigurationProperties(AdminSessionProperties.class)
public class AdminSecurityConfiguration {

    public static final String PATH_PATTERN = "/api/v1/admin/**";
    public static final String LOGIN_PATH = "/api/v1/admin/auth/login";

    @Bean
    @Order(2)
    public SecurityFilterChain adminSecurityFilterChain(
            HttpSecurity http,
            AdminSessionStore sessionStore,
            AdminAccountRepository adminAccountRepository,
            JwtAuthenticationEntryPoint authenticationEntryPoint,
            ObjectMapper objectMapper
    ) throws Exception {
        // 관리자 웹은 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 되돌려 보낸다. 요청마다 토큰을 읽어
        // 첫 요청(세션 확인)부터 쿠키가 내려가게 한다.
        CsrfTokenRequestAttributeHandler csrfRequestHandler = new CsrfTokenRequestAttributeHandler();
        csrfRequestHandler.setCsrfRequestAttributeName(null);
        CookieCsrfTokenRepository csrfTokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfTokenRepository.setCookieCustomizer(cookie -> cookie.secure(true).sameSite("Strict"));

        return http
                .securityMatcher(PATH_PATTERN)
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(csrfRequestHandler)
                        .ignoringRequestMatchers(LOGIN_PATH)
                        // 기본값(CsrfAuthenticationStrategy)은 세션 없는 이 체인에서 인증될 때마다 토큰을 지우고 새로 내려
                        // 요청마다 XSRF-TOKEN이 바뀐다. 세션 고정 공격 대상이 없으므로 끈다.
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                )
                .formLogin(formLogin -> formLogin.disable())
                .httpBasic(httpBasic -> httpBasic.disable())
                .logout(logout -> logout.disable())
                .requestCache(requestCache -> requestCache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(
                        SessionCreationPolicy.STATELESS
                ))
                .authorizeHttpRequests(authorize -> {
                    authorize
                            .requestMatchers(HttpMethod.POST, LOGIN_PATH).permitAll()
                            .requestMatchers("/api/v1/admin/auth/**").authenticated()
                            // This one name-read route enforces REVIEW + reviewer allowlist in the
                            // audited service, so authenticated permission denials are durable too.
                            // Session authentication and CSRF stay in this chain; other REVIEW routes
                            // retain the normal authority matcher below.
                            .requestMatchers(HttpMethod.POST,
                                    "/api/v1/admin/review/identity-verifications/*/verified-name").authenticated();
                    for (AdminPermission permission : AdminPermission.values()) {
                        authorize.requestMatchers(permission.pathPattern())
                                .hasAuthority(permission.authority());
                    }
                    authorize.anyRequest().denyAll();
                })
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(ErrorCode.FORBIDDEN.getStatus().value());
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            objectMapper.writeValue(
                                    response.getOutputStream(),
                                    ApiResponse.failure(ErrorCode.FORBIDDEN)
                            );
                        })
                )
                .addFilterBefore(
                        new AdminSessionAuthenticationFilter(sessionStore, adminAccountRepository),
                        UsernamePasswordAuthenticationFilter.class
                )
                .build();
    }
}
