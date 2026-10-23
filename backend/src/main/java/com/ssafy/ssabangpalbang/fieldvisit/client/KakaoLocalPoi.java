package com.ssafy.ssabangpalbang.fieldvisit.client;

/** 카카오 로컬 카테고리 검색에서 경로·장소 검색에 필요한 필드만 정규화한 값이다. */
public record KakaoLocalPoi(
        String id,
        String name,
        String categoryName,
        String address,
        double latitude,
        double longitude,
        int distanceMeters,
        String placeUrl
) {

    public KakaoLocalPoi(
            String id,
            String name,
            String categoryName,
            String address,
            double latitude,
            double longitude,
            int distanceMeters
    ) {
        this(id, name, categoryName, address, latitude, longitude, distanceMeters, null);
    }
}
