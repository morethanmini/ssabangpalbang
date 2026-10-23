package com.ssafy.ssabangpalbang.media.deidentification.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.media.deidentification.security.DeidentificationAuthenticationFilter;
import com.ssafy.ssabangpalbang.media.deidentification.security.DeidentificationSecurityErrorHandler;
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
 * {@code /internal/v1/deidentification/**} 전용 보안 체인이다. 사용자 JWT 체인과
 * 분리해 GPU 처리기 토큰만 받는다.
 */
@Configuration
@EnableConfigurationProperties(DeidentificationProperties.class)
public class DeidentificationSecurityConfiguration {

    @Bean
    public DeidentificationAuthenticationFilter deidentificationAuthenticationFilter(
            DeidentificationProperties properties
    ) {
        return new DeidentificationAuthenticationFilter(properties);
    }

    @Bean
    public FilterRegistrationBean<DeidentificationAuthenticationFilter>
    deidentificationAuthenticationFilterRegistration(
            DeidentificationAuthenticationFilter filter
    ) {
        FilterRegistrationBean<DeidentificationAuthenticationFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain deidentificationSecurityFilterChain(
            HttpSecurity http,
            DeidentificationAuthenticationFilter authenticationFilter,
            ObjectMapper objectMapper
    ) throws Exception {
        DeidentificationSecurityErrorHandler errorHandler =
                new DeidentificationSecurityErrorHandler(objectMapper);
        return http
                .securityMatcher("/internal/v1/deidentification/**")
                .csrf(csrf -> csrf.disable())
                .formLogin(formLogin -> formLogin.disable())
                .httpBasic(httpBasic -> httpBasic.disable())
                .logout(logout -> logout.disable())
                .requestCache(requestCache -> requestCache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(
                        SessionCreationPolicy.STATELESS
                ))
                .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler)
                )
                .addFilterBefore(authenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
