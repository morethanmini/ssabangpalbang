package com.ssafy.ssabangpalbang.chat.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;

/**
 * BE-028 점검에 막혀 저장하지 않은 채팅 전송. 보낸 사람에게만 전송 ID와 함께 사유를 알린다.
 */
public class ChatSendRejectedException extends BusinessException {

    private final String clientMessageId;

    public ChatSendRejectedException(BusinessException cause, String clientMessageId) {
        super(cause.getErrorCode(), cause.getMessage(), cause.getData());
        this.clientMessageId = clientMessageId;
    }

    public String getClientMessageId() {
        return clientMessageId;
    }
}
