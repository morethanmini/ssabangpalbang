package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import java.util.List;

/** FastAPI {@code POST /internal/v1/stt/distribution} 요청(AI-008). 요청자 본인의 항목만 담는다. */
public record VoiceDistributionAiRequest(
        List<Segment> segments,
        List<Item> items
) {

    public record Segment(int seq, Integer startMs, Integer endMs, String text) {
    }

    public record Item(long checklistItemId, String text) {
    }
}
