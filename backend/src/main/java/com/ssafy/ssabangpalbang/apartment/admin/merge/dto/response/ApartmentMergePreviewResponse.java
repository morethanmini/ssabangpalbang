package com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response;

import java.util.List;
import java.util.Map;

/**
 * 병합 미리보기(S15P31F104-238). 데이터를 바꾸지 않는다. 실행 API는 같은 계산을 다시 한다.
 *
 * @param moves                   테이블 → 대표로 옮길 행 수(0 포함, 고정 순서)
 * @param deletions               {@code apartment_favorite}·{@code apartment_image} → 충돌로 지울 행 수
 * @param mergedHouseholdCount    병합 후 대표 세대수(별칭 합계). 모든 값이 없으면 null. 별칭이 없으면(대표가 수동 단지이거나 흡수 대상이 모두 수동 단지) 대표 현재 값
 * @param mergedParkingSpaceCount 병합 후 대표 주차 대수. 규칙은 세대수와 같다
 */
public record ApartmentMergePreviewResponse(
        Map<String, Integer> moves,
        Map<String, Integer> deletions,
        Integer mergedHouseholdCount,
        Integer mergedParkingSpaceCount,
        List<MergeWarning> warnings
) {
}
