package com.ssafy.ssabangpalbang.aiexecution;

/**
 * Maps the report worker's {@code generation.mode} to run fields (AI-014).
 *
 * <p>{@code LLM}: the model was called and its result was saved. {@code STATIC}: the worker had no
 * usable source and returned its fixed result without calling the model
 * ({@code ai/app/services/report_generation.py}). A model failure fails the report instead of
 * falling back, so there is no "called but not adopted" report today. Anything else is unknown.
 */
record ReportGenerationOutcome(boolean aiCalled, boolean resultAdopted, String fallbackTier) {

    static ReportGenerationOutcome of(String generationMode) {
        if ("LLM".equals(generationMode)) {
            return new ReportGenerationOutcome(true, true, "NONE");
        }
        if ("STATIC".equals(generationMode)) {
            return new ReportGenerationOutcome(false, false, "DETERMINISTIC");
        }
        return null;
    }
}
