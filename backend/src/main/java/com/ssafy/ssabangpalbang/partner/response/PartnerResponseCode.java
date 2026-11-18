package com.ssafy.ssabangpalbang.partner.response;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.*;

@Getter @RequiredArgsConstructor
public enum PartnerResponseCode implements ResponseCode {
    PARTNER_FEED_SUCCESS("PARTNER_FEED_SUCCESS","제휴 조회 상태를 확인했습니다."),
    PARTNER_PREVIEW_SUCCESS("PARTNER_PREVIEW_SUCCESS","제휴 내부 미리보기를 조회했습니다."),
    PARTNER_CREATED("PARTNER_CREATED","제휴 프로필 초안을 등록했습니다."),
    PARTNER_ALREADY_CREATED("PARTNER_ALREADY_CREATED","현재 제휴 프로필을 반환합니다."),
    PARTNER_GET_SUCCESS("PARTNER_GET_SUCCESS","제휴 프로필을 조회했습니다."),
    PARTNER_LIST_SUCCESS("PARTNER_LIST_SUCCESS","제휴 프로필 목록을 조회했습니다."),
    PARTNER_UPDATED("PARTNER_UPDATED","제휴 프로필을 수정했습니다. 재검수가 필요합니다."),
    PARTNER_STATUS_CHANGED("PARTNER_STATUS_CHANGED","제휴 운영 상태를 변경했습니다."),
    PARTNER_REVIEWED("PARTNER_REVIEWED","제휴 검수 결과를 기록했습니다."),
    PARTNER_DELETED("PARTNER_DELETED","제휴 프로필을 논리 삭제했습니다."),
    PARTNER_AUDIT_SUCCESS("PARTNER_AUDIT_SUCCESS","제휴 변경 이력을 조회했습니다.");
    private final String code;
    private final String message;
}
