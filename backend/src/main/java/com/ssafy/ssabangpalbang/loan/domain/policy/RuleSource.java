package com.ssafy.ssabangpalbang.loan.domain.policy;

import java.time.LocalDate;

/**
 * 규칙 버전의 출처. {@code sourceCheckedOn}은 공식 페이지 원문을 직접 확인한 날(규칙 기준일)이다.
 * 공식 페이지에 시행일이 없으면 {@code effectiveFrom}은 null이다(추측하지 않는다).
 */
public record RuleSource(
        String version,
        String sourceUrl,
        LocalDate sourceCheckedOn,
        LocalDate effectiveFrom
) {
}
