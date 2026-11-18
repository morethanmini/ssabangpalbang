package com.ssafy.ssabangpalbang.chatbot.dto;

import java.util.List;

/** 장소 검색 서비스의 결과다. 장소 값은 모두 카카오 응답 원본이며 LLM이 만든 값이 아니다. */
public record PlaceSearchResult(
        Status status,
        ReferencePointKind referencePointKind,
        List<Place> places
) {

    public static final String SCHOOL_ASSIGNMENT_NOTICE =
            "가까운 학교가 배정학교는 아닙니다. 배정 여부는 관할 교육청에서 확인해 주세요.";

    public enum Status {
        FOUND,
        NO_RESULT,
        QUOTA_EXCEEDED,
        PROVIDER_UNAVAILABLE
    }

    public enum ReferencePointKind {
        CURRENT_LOCATION,
        COMPLEX_CENTER
    }

    public record Place(
            String placeId,
            String name,
            String category,
            String address,
            double latitude,
            double longitude,
            int distanceMeters,
            String placeUrl
    ) {
    }

    public PlaceSearchResult {
        places = places == null ? List.of() : List.copyOf(places);
    }
}
