package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import java.util.List;
import java.util.Map;

/**
 * 재연결 미리보기(S15P31F104-226). 실행과 같은 판정 코드로 계산하며 데이터를 바꾸지 않는다.
 *
 * <p>규칙 해제({@code RULE_RELEASE}) 대조: 실행은 규칙을 잃는 거래 {@code ruleDetachCount}건을 먼저 모두 떼어내고
 * ({@code counts.ruleDetached}) 복구 단계에서 원문이 다른 유효 후보와 맞는 거래를 다시 붙인다({@code counts.recoveredTo}).
 * 미리보기는 같은 거래를 최종 결과로 보여 준다: 다른 아파트로 갈 거래는 {@code changes}, 결손으로 남을 거래는 {@code detachCount}.
 * 따라서 {@code ruleDetachCount = counts.ruleDetached}, 규칙을 잃는 거래의 {@code changes} 합 = {@code counts.recoveredTo} 합이다
 * (해제 전부터 PENDING이던 결손의 복구는 {@code pendingRecoverable}와 {@code counts.recovery.resolved}로 따로 본다).
 *
 * @param operation          작업 종류
 * @param aptSeq             범위 aptSeq(전환이면 null)
 * @param aptDong            범위 동(''이면 단지 전체, 전환이면 null)
 * @param fromYm             범위 시작 계약월(없으면 null, {@code REMATCH}에만 있다)
 * @param toYm               범위 끝 계약월(없으면 null, {@code REMATCH}에만 있다)
 * @param targetTransactions 범위 안 저장 거래 수
 * @param changes            아파트가 바뀔 거래 수(변경 전 → 후, 건수 내림차순). 바뀌지 않는 거래는 넣지 않는다
 * @param unchangedCount     아파트가 그대로인 거래 수
 * @param detachCount        결손이 될 거래 수(행 삭제 + PENDING)
 * @param detachReasons      결손 사유별 수
 * @param pendingRecoverable 함께 복구될 범위 안 PENDING 결손 수(이미 PENDING인 결손만)
 * @param skippedNoSource    원문이 없어 재판정할 수 없는 거래 수(바뀌지 않는다, 207 재수집 후 다시 시도)
 * @param ruleDetachCount    규칙 해제로 먼저 떼어낼 거래 수(실행 {@code counts.ruleDetached}). 해제가 아니면 0
 * @param ruleId             수정·해제할 규칙 또는 적용 대상 키에 이미 있는 같은 아파트 규칙 id(없으면 null)
 * @param ingestRunning      적재 Job 실행 중이라 지금 실행하면 409(잠금 없이 본 값, 안내용)
 */
public record RelinkPreviewResponse(
        String operation,
        String aptSeq,
        String aptDong,
        String fromYm,
        String toYm,
        int targetTransactions,
        List<Change> changes,
        int unchangedCount,
        int detachCount,
        Map<String, Integer> detachReasons,
        int pendingRecoverable,
        int skippedNoSource,
        int ruleDetachCount,
        Long ruleId,
        boolean ingestRunning
) {

    public record Change(long fromApartmentId, long toApartmentId, int count) {
    }
}
