package com.ssafy.ssabangpalbang.global.openapi;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.security.SecuritySchemes;
import org.springframework.context.annotation.Configuration;

@Configuration
@SecuritySchemes({
        @SecurityScheme(
                name = "bearerAuth",
                type = SecuritySchemeType.HTTP,
                scheme = "bearer",
                bearerFormat = "JWT"
        ),
        @SecurityScheme(
                name = "internalBearerAuth",
                type = SecuritySchemeType.HTTP,
                scheme = "bearer",
                bearerFormat = "Opaque internal token",
                description = "REPORT_INTERNAL_TOKEN 환경변수와 일치하는 내부 전용 Token"
        ),
        @SecurityScheme(
                name = "batchInternalBearerAuth",
                type = SecuritySchemeType.HTTP,
                scheme = "bearer",
                bearerFormat = "Opaque internal token",
                description = "BATCH_INTERNAL_TOKEN 환경변수와 일치하는 내부 배치 전용 Token"
        )
})
public class OpenApiConfiguration {
}
