package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

/**
 * 수동 단지 등록·수정 요청의 공통 값. 선택값({@code householdCount}, {@code completionYearMonth},
 * {@code parkingSpaceCount})은 모르면 null로 두며 0으로 채우지 않는다.
 */
public interface ManualApartmentInput {

    String name();

    String address();

    String legalDongCode();

    String districtName();

    String dongName();

    Double latitude();

    Double longitude();

    Integer householdCount();

    String completionYearMonth();

    Integer parkingSpaceCount();

    String sourceNote();
}
