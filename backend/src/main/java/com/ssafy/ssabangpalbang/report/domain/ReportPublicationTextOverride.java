package com.ssafy.ssabangpalbang.report.domain;

/**
 * BE-010 2단계: 스터디장이 공개 전 위험 문장을 가린 기록.
 * {@code sourceTextSha256}가 현재 원본 문장과 같을 때만 공개본에 적용한다.
 *
 * <p>지금은 {@link Action#HIDE}만 있다. 문장 고치기는 기록 작성자 재동의 정책이 정해진 뒤 추가한다(팀 결정).
 */
public record ReportPublicationTextOverride(
        String fieldKey,
        Action action,
        String sourceTextSha256
) {

    public enum Action {
        HIDE
    }

    /** 공개본에 들어갈 문장. */
    public String resolvedText() {
        return ReportPublicationTextFields.HIDDEN_TEXT;
    }
}
