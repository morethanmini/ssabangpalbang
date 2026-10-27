package com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response;

import java.util.Map;

/**
 * 병합 실행 결과(S15P31F104-238).
 *
 * @param mergeHistoryId {@code apartment_merge_history.id}
 * @param moves          테이블 → 대표로 옮긴 행 수
 * @param deletions      {@code apartment_favorite}·{@code apartment_image} → 충돌로 지운 행 수
 */
public record ApartmentMergeResponse(
        Long mergeHistoryId,
        Long representativeId,
        Map<String, Integer> moves,
        Map<String, Integer> deletions
) {
}
