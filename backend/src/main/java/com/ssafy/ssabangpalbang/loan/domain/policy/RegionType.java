package com.ssafy.ssabangpalbang.loan.domain.policy;

/**
 * 담보주택 소재지 구분. 디딤돌 면적 기준은 "수도권을 제외한 도시지역이 아닌 읍·면 지역"만 완화된다.
 */
public enum RegionType {
    /** 서울특별시·인천광역시·경기도 */
    METROPOLITAN,
    /** 수도권 밖 도시지역 */
    NON_METRO_URBAN,
    /** 수도권 밖, 도시지역이 아닌 읍·면 지역 */
    NON_METRO_EUP_MYEON
}
