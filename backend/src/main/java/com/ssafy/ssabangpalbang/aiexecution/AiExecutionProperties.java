package com.ssafy.ssabangpalbang.aiexecution;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 실행 기록이 멈춘 것으로 보는 기준이다.
 * 체크리스트는 이 시간이 지난 IN_PROGRESS Run을 다시 시도할 수 있고,
 * 조회는 이 시간을 넘긴 열린 Run을 INCOMPLETE(결과 unknown)로 표시한다.
 */
@ConfigurationProperties(prefix = "ai.execution")
public record AiExecutionProperties(
        @DefaultValue("PT5M") Duration checklistStaleAfter,
        @DefaultValue("PT1H") Duration reportStaleAfter
) {

    public AiExecutionProperties {
        requirePositive(checklistStaleAfter, "checklistStaleAfter");
        requirePositive(reportStaleAfter, "reportStaleAfter");
    }

    public Duration staleAfter(String featureType) {
        return "REPORT".equals(featureType) ? reportStaleAfter : checklistStaleAfter;
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("ai.execution." + name + " must be positive");
        }
    }
}
