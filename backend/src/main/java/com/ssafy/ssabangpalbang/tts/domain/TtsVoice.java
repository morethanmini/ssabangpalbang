package com.ssafy.ssabangpalbang.tts.domain;

/**
 * 팔방이 말투. GPU 워커가 이 값으로 참조 음성(감정)을 고른다(docs/contracts/ai-019-gpu-tts-worker.md).
 * BASIC = 밝은 기본 톤, CALM = 차분한 톤.
 */
public enum TtsVoice {
    BASIC,
    CALM
}
