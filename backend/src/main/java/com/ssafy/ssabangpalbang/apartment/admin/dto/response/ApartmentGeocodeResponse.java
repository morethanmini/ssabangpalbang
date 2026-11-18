package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import java.util.List;

/** 카카오 주소 검색 후보(최대 5건). 결과가 없으면 빈 목록이다. */
public record ApartmentGeocodeResponse(
        List<Candidate> candidates
) {

    public ApartmentGeocodeResponse {
        candidates = List.copyOf(candidates);
    }

    /**
     * @param roadAddress   도로명 주소. 없으면 null
     * @param jibunAddress  지번 주소. 없으면 null
     * @param legalDongCode 법정동코드 10자리. 없으면 null
     */
    public record Candidate(
            String roadAddress,
            String jibunAddress,
            String legalDongCode,
            Double latitude,
            Double longitude
    ) {
    }
}
