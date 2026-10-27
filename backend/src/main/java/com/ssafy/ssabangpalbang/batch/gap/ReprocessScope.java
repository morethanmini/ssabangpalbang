package com.ssafy.ssabangpalbang.batch.gap;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;

/**
 * 결손 재처리 대상 범위. 어느 범위든 {@code data_type='TRANSACTION'}이고 {@code status='PENDING'}인 결손만 처리한다.
 */
public sealed interface ReprocessScope permits ReprocessScope.All, ReprocessScope.AllExceptJobExecution,
        ReprocessScope.ByAptSeq, ReprocessScope.ByAptSeqAndDong, ReprocessScope.ByGapIds {

    /** PENDING 실거래 결손 전체(관리자 전체 재처리). 아무것도 빼지 않는다. */
    static ReprocessScope all() {
        return All.INSTANCE;
    }

    /**
     * PENDING 실거래 결손 전체에서 {@code jobExecutionId} 실행의 수집 Partition이 기록·재관측한 결손을 뺀다
     * (TransactionSyncJob 마지막 Step 전용). 빼는 조건은 {@code task_type='TRANSACTION_INGEST'}이고 {@code task_id}가
     * 그 실행의 {@code transaction_ingest_task} 행인 결손이다. {@code task_id}가 NULL이거나 다른 원장 유형이면 빼지 않는다.
     */
    static ReprocessScope allExceptJobExecution(long jobExecutionId) {
        return new AllExceptJobExecution(jobExecutionId);
    }

    /** payload의 {@code aptSeq}가 같은 결손(관리자 단지 단위 재처리). 앞뒤 공백은 제거해 비교한다. */
    static ReprocessScope byAptSeq(String aptSeq) {
        return new ByAptSeq(aptSeq);
    }

    /**
     * payload의 {@code aptSeq}와 {@code aptDong}이 모두 같은 결손(관리자 동 규칙 적용 후 재처리, S15P31F104-207).
     * {@code aptDong}이 빈 문자열이면 동 정보가 없는 결손만이다(단지 전체는 {@link #byAptSeq(String)}).
     */
    static ReprocessScope byAptSeqAndDong(String aptSeq, String aptDong) {
        return new ByAptSeqAndDong(aptSeq, aptDong);
    }

    /** 결손 id 목록(관리자 선택 재처리). 없는 id·대상 외 상태 id는 건너뛴다. */
    static ReprocessScope byGapIds(Collection<Long> gapIds) {
        return new ByGapIds(Set.copyOf(Objects.requireNonNull(gapIds, "gapIds")));
    }

    final class All implements ReprocessScope {

        private static final All INSTANCE = new All();

        private All() {
        }

        @Override
        public String toString() {
            return "all";
        }
    }

    /** @param jobExecutionId 이 실행의 수집 결손을 뺀다(Spring Batch JOB_EXECUTION_ID, 1 이상) */
    record AllExceptJobExecution(long jobExecutionId) implements ReprocessScope {

        public AllExceptJobExecution {
            if (jobExecutionId <= 0) {
                throw new IllegalArgumentException("jobExecutionId는 1 이상이어야 합니다.");
            }
        }

        @Override
        public String toString() {
            return "all(exceptJobExecution=" + jobExecutionId + ")";
        }
    }

    record ByAptSeq(String aptSeq) implements ReprocessScope {

        public ByAptSeq {
            Objects.requireNonNull(aptSeq, "aptSeq");
            aptSeq = aptSeq.trim();
            if (aptSeq.isEmpty()) {
                throw new IllegalArgumentException("aptSeq가 비어 있습니다.");
            }
        }

        @Override
        public String toString() {
            return "aptSeq=" + aptSeq;
        }
    }

    record ByAptSeqAndDong(String aptSeq, String aptDong) implements ReprocessScope {

        public ByAptSeqAndDong {
            Objects.requireNonNull(aptSeq, "aptSeq");
            aptSeq = aptSeq.trim();
            if (aptSeq.isEmpty()) {
                throw new IllegalArgumentException("aptSeq가 비어 있습니다.");
            }
            aptDong = aptDong == null ? "" : aptDong.trim();
        }

        @Override
        public String toString() {
            return "aptSeq=" + aptSeq + ",aptDong=" + aptDong;
        }
    }

    /** @param gapIds 중복 없는 결손 id(null 원소 불가) */
    record ByGapIds(Set<Long> gapIds) implements ReprocessScope {

        public ByGapIds {
            Objects.requireNonNull(gapIds, "gapIds");
            gapIds = Set.copyOf(gapIds);
        }

        @Override
        public String toString() {
            return "gapIds(" + gapIds.size() + "건)";
        }
    }
}
