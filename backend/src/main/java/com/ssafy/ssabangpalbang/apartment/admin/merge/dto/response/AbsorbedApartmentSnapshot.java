package com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;

/**
 * 흡수 아파트의 병합 직전 값(S15P31F104-238). {@code apartment_merge_history.absorbed_snapshot} 배열 원소와 같은 형식이다.
 */
public record AbsorbedApartmentSnapshot(
        Long id,
        String complexCode,
        ApartmentSource source,
        String name,
        String address,
        Double latitude,
        Double longitude,
        Integer householdCount,
        Integer parkingSpaceCount
) {
}
