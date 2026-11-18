package com.ssafy.ssabangpalbang.apartment.dataload.dto;

/**
 * 카카오 주소 검색 결과 1건(S15P31F104-223 관리자 지오코딩, 미매칭 거리 추천).
 *
 * @param roadAddress   도로명 주소({@code road_address.address_name}). 없으면 null
 * @param jibunAddress  지번 주소({@code address.address_name}). 없으면 null
 * @param legalDongCode 법정동코드 10자리({@code address.b_code}). 없으면 null
 * @param buildingName  건물명({@code road_address.building_name}). 없거나 빈 값이면 null. 참고 표시용이다
 */
public record GeocodingCandidate(
        String roadAddress,
        String jibunAddress,
        String legalDongCode,
        Double longitude,
        Double latitude,
        String buildingName
) {

    /** 건물명 없이 만든다(223 관리자 지오코딩·테스트 픽스처). */
    public GeocodingCandidate(
            String roadAddress,
            String jibunAddress,
            String legalDongCode,
            Double longitude,
            Double latitude
    ) {
        this(roadAddress, jibunAddress, legalDongCode, longitude, latitude, null);
    }
}
