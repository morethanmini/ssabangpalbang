package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import java.util.List;

/** FastAPI {@code POST /internal/v1/stt/distribution} 응답(AI-008). */
public record VoiceDistributionAiResponse(
        List<Span> spans,
        String model,
        Double minScore
) {

    public record Span(
            Integer seq,
            Integer charStart,
            Integer charEnd,
            String text,
            Integer startMs,
            Integer endMs,
            Boolean timeEstimated,
            String status,
            List<Candidate> candidates
    ) {
    }

    public record Candidate(Long checklistItemId, Double score) {
    }
}
