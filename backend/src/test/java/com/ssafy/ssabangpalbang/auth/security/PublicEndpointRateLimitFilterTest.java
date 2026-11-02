package com.ssafy.ssabangpalbang.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PublicEndpointRateLimitFilterTest {

    private static final String KEY =
            "rate-limit:public:/api/v1/auth/login:203.0.113.7";

    private StringRedisTemplate redisTemplate;
    private PublicEndpointRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        filter = new PublicEndpointRateLimitFilter(
                redisTemplate,
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @Test
    void 첫_요청이면_1분_창을_열고_통과시킨다() throws Exception {
        whenCount().thenReturn(1L);
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(loginRequest(), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
        verifyCounted();
    }

    @Test
    void 창_안에서_한도를_넘으면_429와_재시도_시간을_돌려준다() throws Exception {
        whenCount().thenReturn(
                (long) PublicEndpointRateLimitFilter.MAX_REQUESTS_PER_WINDOW + 1
        );
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(loginRequest(), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("60");
        assertThat(response.getContentAsString())
                .contains("COMMON_TOO_MANY_REQUESTS");
    }

    @Test
    void X_Forwarded_For는_무시하고_nginx가_넣은_X_Real_IP로_센다() throws Exception {
        MockHttpServletRequest request = loginRequest();
        request.addHeader("X-Forwarded-For", "1.2.3.4");
        whenCount().thenReturn(2L);

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verifyCounted();
    }

    @Test
    void Redis_장애면_서비스를_막지_않고_통과시킨다() throws Exception {
        whenCount().thenThrow(new RedisConnectionFailureException("down"));
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(loginRequest(), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void POST가_아닌_요청은_세지_않는다() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(
                "GET",
                "/account/delete"
        );
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(redisTemplate);
    }

    private org.mockito.stubbing.OngoingStubbing<Long> whenCount() {
        return when(redisTemplate.execute(
                ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(KEY)), eq("60000"), eq("0")
        ));
    }

    /** 1분 창(60000ms)으로 한 번 센다. 만료를 거는 판단은 Lua(ExpiringCounterLocalRedisTest)에서 확인한다. */
    private void verifyCounted() {
        verify(redisTemplate).execute(
                ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(KEY)), eq("60000"), eq("0")
        );
    }

    private MockHttpServletRequest loginRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST",
                "/api/v1/auth/login"
        );
        request.addHeader("X-Real-IP", "203.0.113.7");
        request.setRemoteAddr("10.0.0.2");
        return request;
    }
}
