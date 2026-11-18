package com.ssafy.ssabangpalbang.broker.dto;

/**
 * 단지 주변 중개사무소 조회 결과(내부 서비스용). 전화번호·담당자·대표자·사업자번호·주소·좌표는
 * 공개 범위 정책이 확정되기 전이라 담지 않는다.
 */
public record NearbyBrokerOffice(Long officeId, String officeName, RegionMatch regionMatch) {

    /** DISTRICT: 사무소가 해당 구를 서비스 지역으로 등록, CITY: 서울 전체(시 코드 11) 등록. */
    public enum RegionMatch {
        DISTRICT, CITY
    }
}
