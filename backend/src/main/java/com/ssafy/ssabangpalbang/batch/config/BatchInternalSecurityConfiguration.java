package com.ssafy.ssabangpalbang.batch.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.BatchRunProperties;
import com.ssafy.ssabangpalbang.batch.web.BatchInternalAuthenticationFilter;
import com.ssafy.ssabangpalbang.batch.web.BatchInternalSecurityErrorHandler;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * {@code /internal/v1/batch/**} 전용 보안 체인(S15P31F104-163). 사용자 JWT 체인보다 먼저 적용하며
 * 내부 Token 인증만 허용한다(리포트 내부 API와 같은 구성).
 */
@Configuration
@EnableConfigurationProperties(BatchRunProperties.class)
public class BatchInternalSecurityConfiguration {

    public static final String PATH_PATTERN = "/internal/v1/batch/**";

    @Bean
    public BatchInternalAuthenticationFilter batchInternalAuthenticationFilter(BatchRunProperties properties) {
        return new BatchInternalAuthenticationFilter(properties);
    }

    /** 서블릿 필터로 자동 등록되면 모든 요청에 적용되므로 끄고, 아래 보안 체인에만 넣는다. */
    @Bean
    public FilterRegistrationBean<BatchInternalAuthenticationFilter> batchInternalAuthenticationFilterRegistration(
            BatchInternalAuthenticationFilter filter
    ) {
        FilterRegistrationBean<BatchInternalAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public BatchInternalSecurityErrorHandler batchInternalSecurityErrorHandler(ObjectMapper objectMapper) {
        return new BatchInternalSecurityErrorHandler(objectMapper);
    }

    @Bean
    @Order(1)
    public SecurityFilterChain batchInternalSecurityFilterChain(
            HttpSecurity http,
            BatchInternalAuthenticationFilter authenticationFilter,
            BatchInternalSecurityErrorHandler securityErrorHandler
    ) throws Exception {
        return http
                .securityMatcher(PATH_PATTERN)
                .csrf(csrf -> csrf.disable())
                .formLogin(formLogin -> formLogin.disable())
                .httpBasic(httpBasic -> httpBasic.disable())
                .logout(logout -> logout.disable())
                .requestCache(requestCache -> requestCache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(securityErrorHandler)
                        .accessDeniedHandler(securityErrorHandler)
                )
                .addFilterBefore(authenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
