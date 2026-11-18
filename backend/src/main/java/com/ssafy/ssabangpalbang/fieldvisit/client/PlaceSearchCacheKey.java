package com.ssafy.ssabangpalbang.fieldvisit.client;

/** 기준 좌표(소수 3자리 반올림)·카테고리·반경·개수가 다른 검색 결과를 섞지 않기 위한 캐시 키다. */
public record PlaceSearchCacheKey(
        String categoryGroupCode,
        long latitudeMilli,
        long longitudeMilli,
        int radiusMeters,
        int limit
) {

    public static PlaceSearchCacheKey of(
            String categoryGroupCode,
            double latitude,
            double longitude,
            int radiusMeters,
            int limit
    ) {
        return new PlaceSearchCacheKey(
                categoryGroupCode,
                Math.round(latitude * 1000),
                Math.round(longitude * 1000),
                radiusMeters,
                limit
        );
    }
}
