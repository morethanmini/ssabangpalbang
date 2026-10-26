package com.ssafy.ssabangpalbang.broker.response;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.*;

@Getter @RequiredArgsConstructor
public enum BrokerResponseCode implements ResponseCode {
    BROKER_CREATED("BROKER_CREATED","중개사무소 초안을 등록했습니다."),
    BROKER_ALREADY_CREATED("BROKER_ALREADY_CREATED","현재 중개사무소 정보를 반환합니다."),
    BROKER_GET_SUCCESS("BROKER_GET_SUCCESS","중개사무소를 조회했습니다."),
    BROKER_LIST_SUCCESS("BROKER_LIST_SUCCESS","중개사무소 목록을 조회했습니다."),
    BROKER_UPDATED("BROKER_UPDATED","중개사무소를 수정했습니다. 재확인이 필요합니다."),
    BROKER_STATUS_CHANGED("BROKER_STATUS_CHANGED","중개사무소 상태를 변경했습니다."),
    BROKER_REVIEWED("BROKER_REVIEWED","중개사무소 확인 결과를 기록했습니다."),
    BROKER_DELETED("BROKER_DELETED","중개사무소를 논리 삭제했습니다."),
    BROKER_AUDIT_SUCCESS("BROKER_AUDIT_SUCCESS","중개사무소 변경 이력을 조회했습니다.");
    private final String code;
    private final String message;
}
