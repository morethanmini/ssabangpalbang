package com.ssafy.ssabangpalbang.chat.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * STOMP ERROR 프레임 본문과 /user/queue/errors 오류 응답이 공통으로 사용하는 형태다.
 *
 * @param clientMessageId 특정 전송이 거절됐을 때만 그 전송의 ID(BE-028). 앱이 어떤 글이 막혔는지 알아 입력칸에 되돌린다
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatErrorPayload(String code, String message, String clientMessageId) {

    public ChatErrorPayload(String code, String message) {
        this(code, message, null);
    }
}
