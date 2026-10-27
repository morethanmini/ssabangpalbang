package com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;

import java.util.List;
import java.util.Map;

/**
 * 수동 단지 삭제·이관 실행 결과(2026-10-26 결정 D1).
 *
 * @param transferHistoryId 이관 이력 id. 재연결이 끝나지 않아 수동 단지를 지우지 않았으면 null
 * @param status            {@code SUCCEEDED}(규칙·재연결·참조 이전·행 삭제 완료), {@code PARTIAL}(일부 재연결만 반영, 수동 단지 유지),
 *                          {@code FAILED}(아무것도 반영하지 않음, 수동 단지 유지)
 * @param relinks           실행한 규칙·재연결 단계(실행 순서). 멈춘 단계까지 담는다
 * @param moves             테이블별 대상 아파트로 옮긴 행 수. 완료가 아니면 빈 값
 * @param deletions         지운 행 수(충돌로 지운 찜·이미지, 대상으로 옮기지 않고 지운 지운 수동 매칭 규칙
 *                          {@code apartment_match_rule}). 완료가 아니면 빈 값
 */
public record ApartmentTransferResponse(
        Long transferHistoryId,
        String status,
        long manualApartmentId,
        long targetApartmentId,
        List<RelinkResult> relinks,
        Map<String, Integer> moves,
        Map<String, Integer> deletions
) {

    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String PARTIAL = "PARTIAL";
    public static final String FAILED = "FAILED";

    public boolean succeeded() {
        return SUCCEEDED.equals(status);
    }

    /**
     * 규칙 1건의 재연결 결과(226 {@code transaction_relink_history} 1행). {@code PARTIAL}·{@code FAILED}면 재연결 재시도 API로 이어서
     * 맞추거나 이관을 다시 실행한다.
     */
    public record RelinkResult(
            String aptSeq,
            String aptDong,
            String operation,
            Long ruleId,
            long relinkHistoryId,
            String status,
            RelinkCounts counts
    ) {
    }
}
