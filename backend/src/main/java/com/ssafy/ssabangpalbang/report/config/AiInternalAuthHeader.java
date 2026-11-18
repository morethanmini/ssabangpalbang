package com.ssafy.ssabangpalbang.report.config;

import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * FastAPI {@code /internal/v1/*} 호출에 내부 토큰을 붙인다(BE-017).
 *
 * <p>AI 서버가 백엔드 {@code /internal/v1/reports}를 부를 때 쓰는 {@code REPORT_INTERNAL_TOKEN}을
 * 반대 방향에도 같이 쓴다. 비어 있으면(로컬) 헤더를 붙이지 않고, AI 서버도 그때는 검사하지 않는다.
 */
public final class AiInternalAuthHeader {

    public static final String TOKEN_PROPERTY = "${ssabangpalbang.report.internal.token:}";

    private AiInternalAuthHeader() {
    }

    public static RestClient.Builder apply(RestClient.Builder builder, String token) {
        if (StringUtils.hasText(token)) {
            builder.defaultHeaders(headers -> headers.setBearerAuth(token.strip()));
        }
        return builder;
    }
}
