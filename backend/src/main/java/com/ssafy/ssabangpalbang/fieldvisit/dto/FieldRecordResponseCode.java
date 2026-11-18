package com.ssafy.ssabangpalbang.fieldvisit.dto;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum FieldRecordResponseCode implements ResponseCode {

    FIELD_RECORD_CREATE_SUCCESS(
            "FIELD_RECORD_CREATE_SUCCESS",
            "현장 기록을 저장했습니다."
    ),
    FIELD_RECORD_ALREADY_CREATED(
            "FIELD_RECORD_ALREADY_CREATED",
            "이미 저장된 현장 기록입니다."
    ),
    FIELD_RECORD_LIST_SUCCESS(
            "FIELD_RECORD_LIST_SUCCESS",
            "현장 기록 목록 조회에 성공했습니다."
    ),
    FIELD_RECORD_UPDATE_SUCCESS(
            "FIELD_RECORD_UPDATE_SUCCESS",
            "현장 기록을 수정했습니다."
    ),
    FIELD_RECORD_DELETE_SUCCESS(
            "FIELD_RECORD_DELETE_SUCCESS",
            "현장 기록을 삭제했습니다."
    ),
    FIELD_RECORD_ALREADY_DELETED(
            "FIELD_RECORD_ALREADY_DELETED",
            "이미 삭제된 현장 기록입니다."
    ),
    FIELD_RECORD_DISTRIBUTION_SUCCESS(
            "FIELD_RECORD_DISTRIBUTION_SUCCESS",
            "음성 기록의 체크리스트 분배 제안을 만들었습니다."
    ),
    FIELD_RECORD_DISTRIBUTION_APPLY_SUCCESS(
            "FIELD_RECORD_DISTRIBUTION_APPLY_SUCCESS",
            "음성 기록 문장을 체크리스트 항목에 반영했습니다."
    ),
    FIELD_RECORD_DISTRIBUTION_ALREADY_APPLIED(
            "FIELD_RECORD_DISTRIBUTION_ALREADY_APPLIED",
            "이미 반영된 요청입니다."
    ),
    FIELD_PHOTO_DRAFT_CREATE_SUCCESS(
            "FIELD_PHOTO_DRAFT_CREATE_SUCCESS",
            "사진 초안을 만들었습니다."
    ),
    FIELD_PHOTO_DRAFT_ALREADY_CREATED(
            "FIELD_PHOTO_DRAFT_ALREADY_CREATED",
            "이미 만든 사진 초안입니다."
    ),
    FIELD_PHOTO_DRAFT_DETAIL_SUCCESS(
            "FIELD_PHOTO_DRAFT_DETAIL_SUCCESS",
            "사진 초안을 조회했습니다."
    ),
    FIELD_PHOTO_DRAFT_APPLY_SUCCESS(
            "FIELD_PHOTO_DRAFT_APPLY_SUCCESS",
            "사진을 고른 항목에 적용했습니다."
    ),
    FIELD_PHOTO_DRAFT_APPLY_REPLAYED(
            "FIELD_PHOTO_DRAFT_APPLY_REPLAYED",
            "이미 적용한 요청입니다."
    ),
    FIELD_PHOTO_DRAFT_CANCEL_SUCCESS(
            "FIELD_PHOTO_DRAFT_CANCEL_SUCCESS",
            "사진 초안을 취소했습니다."
    );

    private final String code;
    private final String message;

    FieldRecordResponseCode(String code, String message) {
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
