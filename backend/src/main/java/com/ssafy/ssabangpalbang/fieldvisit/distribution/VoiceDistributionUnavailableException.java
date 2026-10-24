package com.ssafy.ssabangpalbang.fieldvisit.distribution;

public class VoiceDistributionUnavailableException extends RuntimeException {

    /** AI가 요청 자체를 거부했다(4xx). 다시 시도해도 같으므로 백엔드 버그로 본다. */
    private final boolean rejected;

    public VoiceDistributionUnavailableException(String message, Throwable cause, boolean rejected) {
        super(message, cause);
        this.rejected = rejected;
    }

    public VoiceDistributionUnavailableException(String message) {
        super(message);
        this.rejected = false;
    }

    public boolean isRejected() {
        return rejected;
    }
}
