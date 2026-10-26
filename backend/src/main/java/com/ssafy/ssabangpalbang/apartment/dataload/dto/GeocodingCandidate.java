package com.ssafy.ssabangpalbang.apartment.dataload.dto;

/**
 * 카카오 주소 검색 결과 1건(S15P31F104-223 관리자 지오코딩).
 *
 * @param roadAddress   도로명 주소({@code road_address.address_name}). 없으면 null
 * @param jibunAddress  지번 주소({@code address.address_name}). 없으면 null
 * @param legalDongCode 법정동코드 10자리({@code address.b_code}). 없으면 null
 */
public record GeocodingCandidate(
        String roadAddress,
        String jibunAddress,
        String legalDongCode,
        Double longitude,
        Double latitude
) {
}
