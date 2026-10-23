package com.ssafy.ssabangpalbang.fieldvisit.service;

import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiGenerateResponse;
import java.util.List;

/**
 * AI 또는 fallback으로 확정된 체크리스트 항목 묶음이다.
 */
public record GeneratedChecklistContent(
        ChecklistAiGenerateResponse response,
        boolean fallback,
        ChecklistFallbackReason fallbackReason,
        boolean aiCalled,
        String fallbackTier,
        List<FallbackStep> fallbackTrail
) {

    public GeneratedChecklistContent {
        fallbackTrail = List.copyOf(fallbackTrail);
    }

    public record FallbackStep(String stage, ChecklistFallbackReason reason) { }

    public static GeneratedChecklistContent ai(ChecklistAiGenerateResponse response) {
        return new GeneratedChecklistContent(response, false, null, true, "NONE", List.of());
    }

    public static GeneratedChecklistContent fallback(
            ChecklistAiGenerateResponse response,
            ChecklistFallbackReason reason
    ) {
        return fallback(response, reason, reason.name().startsWith("AI_"),
                "HARDCODED", List.of(new FallbackStep("HARDCODED", reason)));
    }

    public static GeneratedChecklistContent fallback(ChecklistAiGenerateResponse response,
            ChecklistFallbackReason reason, boolean aiCalled, String tier,
            List<FallbackStep> trail) {
        return new GeneratedChecklistContent(response, true, reason, aiCalled, tier, trail);
    }
}
