package com.ssafy.ssabangpalbang.report.domain;

/**
 * BE-010 2단계: 스터디장이 공개 전 위험 문장을 가리거나(HIDE) 고친(REPLACE) 기록.
 * {@code sourceTextSha256}가 현재 원본 문장과 같을 때만 공개본에 적용한다.
 */
public record ReportPublicationTextOverride(
        String fieldKey,
        Action action,
        String replacementText,
        String sourceTextSha256
) {

    public enum Action {
        HIDE,
        REPLACE
    }

    /** 공개본에 들어갈 문장. */
    public String resolvedText() {
        return action == Action.HIDE ? ReportPublicationTextFields.HIDDEN_TEXT : replacementText;
    }
}
