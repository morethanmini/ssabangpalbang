package com.ssafy.ssabangpalbang.batch.web.dto;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum BatchResponseCode implements ResponseCode {
    BATCH_PIPELINE_STARTED(
            "BATCH_PIPELINE_STARTED",
            "적재 파이프라인을 시작했습니다."
    ),
    BATCH_JOB_RESTARTED(
            "BATCH_JOB_RESTARTED",
            "적재 작업을 재시작했습니다."
    ),
    BATCH_STATUS_SUCCESS(
            "BATCH_STATUS_SUCCESS",
            "적재 수집 상태를 조회했습니다."
    );

    private final String code;
    private final String message;

    BatchResponseCode(String code, String message) {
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
