package com.ssafy.ssabangpalbang.listing.response;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.*;
@Getter @RequiredArgsConstructor
public enum ListingResponseCode implements ResponseCode {
    LISTING_FEED_SUCCESS("LISTING_FEED_SUCCESS","앱 매물 조회 상태를 확인했습니다."),
    LISTING_DETAIL_SUCCESS("LISTING_DETAIL_SUCCESS","공개 매물을 조회했습니다."),
    LISTING_CREATED("LISTING_CREATED","매물 초안을 등록했습니다."),
    LISTING_ALREADY_CREATED("LISTING_ALREADY_CREATED","현재 관리 매물을 반환합니다."),
    LISTING_GET_SUCCESS("LISTING_GET_SUCCESS","관리 매물을 조회했습니다."),
    LISTING_LIST_SUCCESS("LISTING_LIST_SUCCESS","관리 매물 목록을 조회했습니다."),
    LISTING_APARTMENT_SEARCH_SUCCESS("LISTING_APARTMENT_SEARCH_SUCCESS","매물에 연결할 단지를 검색했습니다."),
    LISTING_UPDATED("LISTING_UPDATED","매물 내용을 수정했습니다. 재검수가 필요합니다."),
    LISTING_STATUS_CHANGED("LISTING_STATUS_CHANGED","매물 운영 상태를 변경했습니다."),
    LISTING_REVIEWED("LISTING_REVIEWED","매물 검수 결과를 기록했습니다."),
    LISTING_DELETED("LISTING_DELETED","매물을 논리 삭제했습니다."),
    LISTING_AUDIT_SUCCESS("LISTING_AUDIT_SUCCESS","매물 변경 이력을 조회했습니다."),
    LISTING_REVISION_SUCCESS("LISTING_REVISION_SUCCESS","매물 상세 버전을 조회했습니다.");
    private final String code;
    private final String message;
}
