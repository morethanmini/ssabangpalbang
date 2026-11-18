package com.ssafy.ssabangpalbang.media.deidentification;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum DeidentificationResponseCode implements ResponseCode {

    DEID_TASK_CLAIMED("DEID_TASK_CLAIMED", "비식별화 작업을 맡았습니다."),
    DEID_UPLOAD_ISSUED("DEID_UPLOAD_ISSUED", "가린 사본 업로드 주소를 발급했습니다."),
    DEID_TASK_COMPLETED("DEID_TASK_COMPLETED", "비식별화 결과를 저장했습니다."),
    DEID_TASK_FAILED("DEID_TASK_FAILED", "비식별화 실패를 기록했습니다."),
    OBSERVATION_TASK_CLAIMED("OBSERVATION_TASK_CLAIMED", "사진 관찰 작업을 맡았습니다."),
    OBSERVATION_TASK_COMPLETED("OBSERVATION_TASK_COMPLETED", "사진 관찰 결과를 저장했습니다."),
    OBSERVATION_TASK_FAILED("OBSERVATION_TASK_FAILED", "사진 관찰 실패를 기록했습니다."),
    STT_TASK_CLAIMED("STT_TASK_CLAIMED", "녹음 변환 작업을 맡았습니다."),
    STT_TASK_COMPLETED("STT_TASK_COMPLETED", "녹음 변환 결과를 저장했습니다."),
    STT_TASK_FAILED("STT_TASK_FAILED", "녹음 변환 실패를 기록했습니다."),
    TTS_TASK_CLAIMED("TTS_TASK_CLAIMED", "팔방이 음성 작업을 맡았습니다."),
    TTS_UPLOAD_ISSUED("TTS_UPLOAD_ISSUED", "팔방이 음성 업로드 주소를 발급했습니다."),
    TTS_TASK_COMPLETED("TTS_TASK_COMPLETED", "팔방이 음성을 저장했습니다."),
    TTS_TASK_FAILED("TTS_TASK_FAILED", "팔방이 음성 실패를 기록했습니다.");

    private final String code;
    private final String message;

    DeidentificationResponseCode(String code, String message) {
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
