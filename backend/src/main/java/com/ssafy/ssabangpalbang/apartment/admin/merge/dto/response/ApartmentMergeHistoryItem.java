package com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 병합 이력 1건(S15P31F104-238). 옮긴 행 id는 남기지 않는다(되돌리기 없음).
 *
 * @param absorbedIds      흡수한(지금은 없는) 아파트 id
 * @param absorbedSnapshot 흡수 아파트의 병합 직전 값
 * @param mergedBy         병합한 관리자 계정(admin_account) id
 */
public record ApartmentMergeHistoryItem(
        Long id,
        Long representativeId,
        List<Long> absorbedIds,
        List<AbsorbedApartmentSnapshot> absorbedSnapshot,
        Map<String, Integer> moves,
        Map<String, Integer> deletions,
        Long mergedBy,
        OffsetDateTime mergedAt
) {
}
