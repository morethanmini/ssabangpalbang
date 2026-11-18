package com.ssafy.ssabangpalbang.batch.gap;

/**
 * 결손 재처리 1회 결과.
 *
 * <p>{@code targeted = resolved + stillFailed + excluded + (payload를 읽지 못한 결손) + failedWithError}
 * (단, 잠금 조회 자체가 실패한 경우는 아래 {@code failedWithError} 설명 참고).
 *
 * @param targeted        이번 실행이 잠가 처리를 시도한 PENDING 실거래 결손 수(오류로 롤백된 묶음 포함)
 * @param resolved        실거래 UPSERT와 함께 {@code RESOLVED}로 닫은 결손 수(커밋된 묶음만)
 * @param stillFailed     다시 실패해 PENDING으로 남기고 {@code retry_count}를 올린 결손 수(커밋된 묶음만)
 * @param skipped         처리하지 않은 수: payload를 읽지 못한 결손(상태 변경 없음) + id 범위에서 대상이 아니었던 id
 *                        (없음·PENDING 아님·아파트 결손·다른 실행이 잠금 중·오류로 중단돼 도달하지 못함)
 * @param failedWithError DB 오류 등으로 롤백된 묶음의 결손 수. 0보다 크면 재처리는 그 묶음에서 멈췄다.
 *                        잠금 조회 자체가 실패해 묶음 크기를 모르면 1로 두고 {@code targeted}에는 더하지 않는다
 * @param excluded        살아 있는 제외 규칙(S15P31F104-207)에 걸려 매칭 전에 {@code IGNORED}로 닫은 결손 수(커밋된 묶음만)
 */
public record ReprocessResult(
        int targeted,
        int resolved,
        int stillFailed,
        int skipped,
        int failedWithError,
        int excluded
) {

    public static final ReprocessResult EMPTY = new ReprocessResult(0, 0, 0, 0, 0, 0);

    /** 제외 규칙이 없던 161 결과 형식(excluded = 0). */
    public ReprocessResult(int targeted, int resolved, int stillFailed, int skipped, int failedWithError) {
        this(targeted, resolved, stillFailed, skipped, failedWithError, 0);
    }

    public boolean hasError() {
        return failedWithError > 0;
    }
}
