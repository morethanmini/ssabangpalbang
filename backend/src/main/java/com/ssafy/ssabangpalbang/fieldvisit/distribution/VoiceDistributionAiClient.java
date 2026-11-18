package com.ssafy.ssabangpalbang.fieldvisit.distribution;

public interface VoiceDistributionAiClient {

    /**
     * @throws VoiceDistributionUnavailableException AI 서버 연결 실패·오류 응답·잘못된 응답
     */
    VoiceDistributionAiResponse distribute(VoiceDistributionAiRequest request);
}
