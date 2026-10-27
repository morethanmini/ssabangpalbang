package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;

/**
 * 관리자 요청 뒤 즉시 실행한 결손 재처리(161) 결과(S15P31F104-207).
 *
 * @param status {@code COMPLETED}(오류 없음), {@code FAILED}(묶음 오류로 중단, 규칙은 남고 다음 정기 실행이 처리),
 *               {@code NOT_RUN}(재처리할 결손이 없어 실행하지 않음)
 */
public record ReprocessSummary(
        Status status,
        int targeted,
        int resolved,
        int stillFailed,
        int skipped,
        int failedWithError,
        int excluded
) {

    public enum Status {
        COMPLETED,
        FAILED,
        NOT_RUN
    }

    public static ReprocessSummary of(ReprocessResult result) {
        return new ReprocessSummary(
                result.hasError() ? Status.FAILED : Status.COMPLETED,
                result.targeted(),
                result.resolved(),
                result.stillFailed(),
                result.skipped(),
                result.failedWithError(),
                result.excluded()
        );
    }

    public static ReprocessSummary failed() {
        return new ReprocessSummary(Status.FAILED, 0, 0, 0, 0, 1, 0);
    }

    public static ReprocessSummary notRun() {
        return new ReprocessSummary(Status.NOT_RUN, 0, 0, 0, 0, 0, 0);
    }
}
