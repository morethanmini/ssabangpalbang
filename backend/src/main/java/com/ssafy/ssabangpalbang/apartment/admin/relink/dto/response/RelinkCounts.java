package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;

import java.util.List;

/**
 * 재연결 건수({@code transaction_relink_history.counts} JSON, S15P31F104-226). 재시도까지 누적한다.
 *
 * @param scanned         범위 안에서 판정한 저장 거래 수(커밋된 묶음만)
 * @param relinked        다른 아파트로 옮긴 수
 * @param unchanged       아파트가 그대로인 수(매칭 방식·버전만 바뀐 경우 포함)
 * @param detached        재판정에서 매칭에 실패해 결손으로 옮긴 수
 * @param skippedNoSource 원문이 없어 재판정하지 못한 수(바꾸지 않음)
 * @param ruleDetached    규칙 해제(D2 삭제 서비스)로 떼어낸 수
 * @param recovery        범위 안 PENDING 결손 복구(161 재처리) 결과. 실행 전이면 null
 * @param recoveredTo     이 실행이 떼어낸 거래(항목 {@code DETACHED}) 중 복구 단계 뒤 다시 저장된 거래의 아파트별 수(건수 내림차순).
 *                        규칙 해제 미리보기의 {@code changes}와 대조한다. 복구 단계 전이면 null
 */
public record RelinkCounts(
        int scanned,
        int relinked,
        int unchanged,
        int detached,
        int skippedNoSource,
        int ruleDetached,
        Recovery recovery,
        List<RecoveredTo> recoveredTo
) {

    public static final RelinkCounts EMPTY = new RelinkCounts(0, 0, 0, 0, 0, 0, null, null);

    /** 이력 JSON 읽기는 정규 생성자(8개)로 한다. */
    @JsonCreator
    public RelinkCounts {
    }

    /** {@code recoveredTo} 없이 만든다(복구 단계 전, 기존 호출 호환). */
    public RelinkCounts(
            int scanned,
            int relinked,
            int unchanged,
            int detached,
            int skippedNoSource,
            int ruleDetached,
            Recovery recovery
    ) {
        this(scanned, relinked, unchanged, detached, skippedNoSource, ruleDetached, recovery, null);
    }

    public RelinkCounts plus(RelinkCounts other) {
        return new RelinkCounts(
                scanned + other.scanned,
                relinked + other.relinked,
                unchanged + other.unchanged,
                detached + other.detached,
                skippedNoSource + other.skippedNoSource,
                ruleDetached + other.ruleDetached,
                Recovery.plus(recovery, other.recovery),
                other.recoveredTo != null ? other.recoveredTo : recoveredTo
        );
    }

    public RelinkCounts withRuleDetached(int count) {
        return new RelinkCounts(scanned, relinked, unchanged, detached, skippedNoSource, ruleDetached + count, recovery,
                recoveredTo);
    }

    public RelinkCounts withRecovery(Recovery value) {
        return new RelinkCounts(scanned, relinked, unchanged, detached, skippedNoSource, ruleDetached,
                Recovery.plus(recovery, value), recoveredTo);
    }

    /** 복구 단계 뒤 DB에서 다시 센 값으로 바꾼다(누적하지 않는다). */
    public RelinkCounts withRecoveredTo(List<RecoveredTo> value) {
        return new RelinkCounts(scanned, relinked, unchanged, detached, skippedNoSource, ruleDetached, recovery,
                value == null ? null : List.copyOf(value));
    }

    /** 161 재처리 결과(재시도마다 더한다). */
    public record Recovery(int targeted, int resolved, int stillFailed, int excluded, int skipped, int failedWithError) {

        public static Recovery of(ReprocessResult result) {
            return new Recovery(result.targeted(), result.resolved(), result.stillFailed(), result.excluded(),
                    result.skipped(), result.failedWithError());
        }

        static Recovery plus(Recovery left, Recovery right) {
            if (left == null) {
                return right;
            }
            if (right == null) {
                return left;
            }
            return new Recovery(
                    left.targeted + right.targeted,
                    left.resolved + right.resolved,
                    left.stillFailed + right.stillFailed,
                    left.excluded + right.excluded,
                    left.skipped + right.skipped,
                    left.failedWithError + right.failedWithError
            );
        }
    }

    /** 떼어낸 거래가 복구 단계에서 다시 붙은 아파트와 그 수. */
    public record RecoveredTo(long apartmentId, int count) {
    }
}
