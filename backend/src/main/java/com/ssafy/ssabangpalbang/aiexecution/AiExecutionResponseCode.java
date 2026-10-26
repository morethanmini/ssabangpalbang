package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum AiExecutionResponseCode implements ResponseCode {
    AI_EXECUTION_LIST_SUCCESS("AI_EXECUTION_LIST_SUCCESS", "AI 실행 목록을 조회했습니다."),
    AI_EXECUTION_GET_SUCCESS("AI_EXECUTION_GET_SUCCESS", "AI 실행 상세를 조회했습니다."),
    AI_EXECUTION_SUMMARY_SUCCESS("AI_EXECUTION_SUMMARY_SUCCESS", "AI 실행 요약을 조회했습니다.");

    private final String code;
    private final String message;
}
