package com.ssafy.ssabangpalbang.fieldvisit.photojob.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum PhotoJobResponseCode implements ResponseCode {

    FIELD_PHOTO_JOB_STATUS_SUCCESS(
            "FIELD_PHOTO_JOB_STATUS_SUCCESS",
            "사진 처리 상태 조회에 성공했습니다."
    ),
    FIELD_PHOTO_JOB_RETRY_ACCEPTED(
            "FIELD_PHOTO_JOB_RETRY_ACCEPTED",
            "사진 처리를 다시 시작했습니다."
    ),
    FIELD_PHOTO_JOB_ALREADY_IN_PROGRESS(
            "FIELD_PHOTO_JOB_ALREADY_IN_PROGRESS",
            "사진 처리가 이미 진행 중입니다."
    ),
    FIELD_PHOTO_JOB_CANCELED(
            "FIELD_PHOTO_JOB_CANCELED",
            "사진 처리를 취소했습니다."
    ),
    FIELD_PHOTO_JOB_ALREADY_CANCELED(
            "FIELD_PHOTO_JOB_ALREADY_CANCELED",
            "이미 취소된 사진 처리 작업입니다."
    ),
    FIELD_PHOTO_JOB_DECISION_SAVED(
            "FIELD_PHOTO_JOB_DECISION_SAVED",
            "사진 사용 선택을 저장했습니다."
    ),
    FIELD_PHOTO_JOB_DECISION_ALREADY_SAVED(
            "FIELD_PHOTO_JOB_DECISION_ALREADY_SAVED",
            "이미 저장된 사진 사용 선택입니다."
    );

    private final String code;
    private final String message;

    PhotoJobResponseCode(String code, String message) {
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
