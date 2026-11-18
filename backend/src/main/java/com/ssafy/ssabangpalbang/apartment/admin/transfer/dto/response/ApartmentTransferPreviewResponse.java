package com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkPreviewResponse;

import java.util.List;
import java.util.Map;

/**
 * 수동 단지 삭제·이관 미리보기(2026-10-26 결정 D1). 실행과 같은 계획·검사로 계산하며 데이터를 바꾸지 않는다.
 *
 * @param transactionCount          수동 단지에 붙은 저장 거래 수
 * @param transactionsByAptSeq      aptSeq별 저장 거래 수(aptSeq 오름차순, aptSeq 없는 거래 제외)
 * @param transactionsWithoutAptSeq aptSeq가 없어 규칙 없이 대상으로 바로 옮길 거래 수
 * @param relinks                   만들거나 바꿀 수동 규칙과 그 재연결(226 엔진, 전체 기간) 미리보기. 실행 순서다
 * @param moves                     테이블별 대상 아파트로 옮길 행 수(238 참조 이전 규칙). {@code apartment_transaction}은 재연결 뒤
 *                                  남아 바로 옮길 거래 수(= aptSeq 없는 거래)다
 * @param deletions                 지울 행 수. 충돌로 지울 {@code apartment_favorite}·{@code apartment_image}와, 대상으로 옮기지 않고
 *                                  지울 지운 수동 매칭 규칙 {@code apartment_match_rule}(이번 {@code RULE_UPDATE}로 지워질 옛 규칙
 *                                  포함, round1 N1). {@code moves.apartment_match_rule}은 옮길 살아 있는 규칙만 센다
 * @param warnings                  경고(막지 않음)
 * @param ingestRunning             적재·다른 관리자 변경이 실행 중이라 지금 실행하면 409(잠금 없이 본 값, 안내용)
 */
public record ApartmentTransferPreviewResponse(
        long manualApartmentId,
        long targetApartmentId,
        int transactionCount,
        List<AptSeqTransactionCount> transactionsByAptSeq,
        int transactionsWithoutAptSeq,
        List<RelinkStep> relinks,
        Map<String, Integer> moves,
        Map<String, Integer> deletions,
        List<TransferWarning> warnings,
        boolean ingestRunning
) {

    public record AptSeqTransactionCount(String aptSeq, int count) {
    }

    /**
     * 규칙 1건과 그 재연결 미리보기.
     *
     * @param aptDong            빈 문자열이면 단지 전체 규칙(재연결 범위도 그 aptSeq 전체)
     * @param operation          {@code RULE_APPLY}(새 규칙, 또는 이미 대상 아파트를 가리키는 규칙 재사용) 또는
     *                           {@code RULE_UPDATE}(수동 단지를 가리키던 규칙을 대상 아파트로 바꿈)
     * @param ruleId             바꿀 규칙 또는 재사용할 규칙 id. 새로 만들면 null
     * @param targetTransactions 재연결 범위 안 저장 거래 수(수동 단지 외 아파트 거래 포함)
     * @param changes            아파트가 바뀔 거래 수(변경 전 → 후)
     */
    public record RelinkStep(
            String aptSeq,
            String aptDong,
            String operation,
            Long ruleId,
            int targetTransactions,
            List<RelinkPreviewResponse.Change> changes,
            int unchangedCount,
            int detachCount,
            int pendingRecoverable,
            int skippedNoSource
    ) {
    }
}
