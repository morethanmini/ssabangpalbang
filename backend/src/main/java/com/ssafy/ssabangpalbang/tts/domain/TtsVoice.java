package com.ssafy.ssabangpalbang.tts.domain;

/**
 * 팔방이 말투. GPU 워커가 이 값으로 참조 음성(감정)을 고른다(docs/contracts/ai-019-gpu-tts-worker.md).
 * CALM = 차분한 톤(리포트 요약·사진 분석), PLAYFUL = 장난스러운 톤(임장 마무리). GPU는 모르는 값을 CALM으로 읽는다.
 */
public enum TtsVoice {
    CALM,
    PLAYFUL
}
