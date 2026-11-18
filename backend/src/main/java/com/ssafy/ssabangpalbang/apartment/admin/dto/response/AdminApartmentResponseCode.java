package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum AdminApartmentResponseCode implements ResponseCode {
    ADMIN_APARTMENT_LIST_SUCCESS(
            "ADMIN_APARTMENT_LIST_SUCCESS",
            "관리자 아파트 목록 조회에 성공했습니다."
    ),
    ADMIN_APARTMENT_DETAIL_SUCCESS(
            "ADMIN_APARTMENT_DETAIL_SUCCESS",
            "관리자 아파트 상세 조회에 성공했습니다."
    ),
    ADMIN_APARTMENT_DUPLICATE_CHECK_SUCCESS(
            "ADMIN_APARTMENT_DUPLICATE_CHECK_SUCCESS",
            "아파트 중복 확인을 마쳤습니다."
    ),
    ADMIN_APARTMENT_GEOCODE_SUCCESS(
            "ADMIN_APARTMENT_GEOCODE_SUCCESS",
            "주소 좌표 검색에 성공했습니다."
    ),
    ADMIN_APARTMENT_CREATE_SUCCESS(
            "ADMIN_APARTMENT_CREATE_SUCCESS",
            "아파트를 수동 등록했습니다."
    ),
    ADMIN_APARTMENT_UPDATE_SUCCESS(
            "ADMIN_APARTMENT_UPDATE_SUCCESS",
            "수동 등록 아파트를 수정했습니다."
    ),
    ADMIN_APARTMENT_KAPT_DUPLICATE_LIST_SUCCESS(
            "ADMIN_APARTMENT_KAPT_DUPLICATE_LIST_SUCCESS",
            "K-apt 중복 의심 보류 목록 조회에 성공했습니다."
    ),
    ADMIN_APARTMENT_CONVERT_SUCCESS(
            "ADMIN_APARTMENT_CONVERT_SUCCESS",
            "수동 등록 아파트를 K-apt 단지로 전환했습니다."
    ),
    ADMIN_APARTMENT_KAPT_DISTINCT_SUCCESS(
            "ADMIN_APARTMENT_KAPT_DISTINCT_SUCCESS",
            "K-apt 단지를 별개 단지로 확정했습니다."
    ),
    ADMIN_APARTMENT_MERGE_PREVIEW_SUCCESS(
            "ADMIN_APARTMENT_MERGE_PREVIEW_SUCCESS",
            "아파트 병합 미리보기를 계산했습니다."
    ),
    ADMIN_APARTMENT_MERGE_SUCCESS(
            "ADMIN_APARTMENT_MERGE_SUCCESS",
            "아파트를 병합했습니다."
    ),
    ADMIN_APARTMENT_MERGE_HISTORY_SUCCESS(
            "ADMIN_APARTMENT_MERGE_HISTORY_SUCCESS",
            "아파트 병합 이력 조회에 성공했습니다."
    ),
    ADMIN_APARTMENT_MERGE_CANDIDATES_SUCCESS(
            "ADMIN_APARTMENT_MERGE_CANDIDATES_SUCCESS",
            "아파트 병합 후보 조회에 성공했습니다."
    ),
    ADMIN_APARTMENT_TRANSFER_PREVIEW_SUCCESS(
            "ADMIN_APARTMENT_TRANSFER_PREVIEW_SUCCESS",
            "수동 단지 삭제·이관 미리보기를 계산했습니다."
    ),
    ADMIN_APARTMENT_TRANSFER_SUCCESS(
            "ADMIN_APARTMENT_TRANSFER_SUCCESS",
            "수동 단지를 이관하고 삭제했습니다."
    ),
    ADMIN_APARTMENT_TRANSFER_INCOMPLETE(
            "ADMIN_APARTMENT_TRANSFER_INCOMPLETE",
            "거래 재연결이 끝나지 않아 수동 단지를 삭제하지 않았습니다. 재연결을 재시도하거나 이관을 다시 실행해 주세요."
    );

    private final String code;
    private final String message;

    AdminApartmentResponseCode(String code, String message) {
        this.code = code;
        this.message = message;
    }

    @Override
    public String getCode() {
        return code;
    }

    @Override
    public String getMessage() {
        return message;
    }
}
