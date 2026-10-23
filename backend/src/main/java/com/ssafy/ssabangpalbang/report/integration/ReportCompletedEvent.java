package com.ssafy.ssabangpalbang.report.integration;

import java.util.Objects;

/**
 * Published only after a report's first successful completion has been
 * prepared inside the enclosing transaction.
 *
 * @param publicTextHeld BE-010 공개 텍스트 일부가 개인정보 재검증에 걸려 보류 문구로
 *                       바뀌었는지 여부. true면 자동 게시물·RAG 색인을 만들지 않는다.
 */
public record ReportCompletedEvent(
        Long reportId,
        Long studyId,
        boolean publicTextHeld
) {

    public ReportCompletedEvent {
        Objects.requireNonNull(reportId);
        Objects.requireNonNull(studyId);
    }

    /**
     * 보류 여부와 무관한 구독자 테스트용 호환 생성자다(보류 없음).
     * 운영 코드는 보류 여부를 반드시 넘기는 정식 생성자를 쓴다.
     */
    public ReportCompletedEvent(Long reportId, Long studyId) {
        this(reportId, studyId, false);
    }
}
