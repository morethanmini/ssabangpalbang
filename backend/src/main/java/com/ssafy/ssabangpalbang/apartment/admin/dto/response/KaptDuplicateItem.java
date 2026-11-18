package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 동기화가 수동 단지와 같아 보여 보류한 K-apt 단지 1건({@code ingest_gap} PENDING {@code MANUAL_DUPLICATE_SUSPECTED}).
 *
 * @param address               K-apt 도로명 주소, 없으면 지번 주소
 * @param candidateApartmentIds 보류 당시 같아 보인 수동 단지 id
 * @param lastSeenAt            마지막으로 동기화가 다시 관측한 시각
 */
public record KaptDuplicateItem(
        Long gapId,
        String kaptCode,
        String kaptName,
        String address,
        List<Long> candidateApartmentIds,
        OffsetDateTime lastSeenAt
) {
}
