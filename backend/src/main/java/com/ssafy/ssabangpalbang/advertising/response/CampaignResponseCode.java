package com.ssafy.ssabangpalbang.advertising.response;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter @RequiredArgsConstructor
public enum CampaignResponseCode implements ResponseCode {
    CAMPAIGN_FEED_SUCCESS("CAMPAIGN_FEED_SUCCESS","분양 광고 조회 결과입니다."),
    CAMPAIGN_DETAIL_SUCCESS("CAMPAIGN_DETAIL_SUCCESS","분양 광고 상세를 조회했습니다."),
    CAMPAIGN_PREVIEW_SUCCESS("CAMPAIGN_PREVIEW_SUCCESS","관리자 광고 미리보기를 조회했습니다. 외부 노출은 비활성 상태입니다."),
    CAMPAIGN_CREATED("CAMPAIGN_CREATED","캠페인 초안을 등록했습니다."),
    CAMPAIGN_ALREADY_CREATED("CAMPAIGN_ALREADY_CREATED","현재 캠페인 정보를 반환합니다."),
    CAMPAIGN_GET_SUCCESS("CAMPAIGN_GET_SUCCESS","캠페인을 조회했습니다."),
    CAMPAIGN_LIST_SUCCESS("CAMPAIGN_LIST_SUCCESS","캠페인 목록을 조회했습니다."),
    CAMPAIGN_AUDIT_SUCCESS("CAMPAIGN_AUDIT_SUCCESS","캠페인 변경·검수 이력을 조회했습니다."),
    CAMPAIGN_UPDATED("CAMPAIGN_UPDATED","새 소재 버전을 저장했습니다. 재검토가 필요합니다."),
    CAMPAIGN_STATUS_CHANGED("CAMPAIGN_STATUS_CHANGED","캠페인 관리 상태를 변경했습니다."),
    CAMPAIGN_REVIEWED("CAMPAIGN_REVIEWED","캠페인 검수 결과를 기록했습니다."),
    CAMPAIGN_DELETED("CAMPAIGN_DELETED","캠페인을 논리 삭제했습니다.");
    private final String code;
    private final String message;
}
