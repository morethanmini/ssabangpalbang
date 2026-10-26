package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;

import java.time.OffsetDateTime;

public record AdminApartmentListItem(
        Long id,
        String complexCode,
        String name,
        String address,
        String districtName,
        String dongName,
        ApartmentSource source,
        Integer householdCount,
        OffsetDateTime updatedAt
) {
}
