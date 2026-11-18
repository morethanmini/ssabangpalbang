package com.ssafy.ssabangpalbang.moderation.domain;

/** PM-009 회원 제재 종류. 경고는 기록만, 소통 제한은 정해진 시간 동안 남에게 보이는 쓰기를 막는다(BE-025). */
public enum MemberSanctionType {
    WARNING,
    COMMUNICATION_RESTRICTION
}
