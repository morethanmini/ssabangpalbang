package com.ssafy.ssabangpalbang.aiexecution;

/**
 * Maps the report worker's {@code generation.mode} to run fields (AI-014).
 *
 * <p>{@code LLM}: the model was called and its result was saved. {@code STATIC}: the worker had no
 * usable source and returned its fixed result without calling the model
 * ({@code ai/app/services/report_generation.py}). A model failure fails the report instead of
 * falling back, so there is no "called but not adopted" report today. Anything else is unknown.
 *
 * <p>{@code result_adopted} means "this run's result is the one saved and shown", as for a
 * checklist fallback (adopted=true with a non-NONE tier). The STATIC result is saved and shown,
 * so it is adopted; the tier says it is a default form.
 */
record ReportGenerationOutcome(boolean aiCalled, boolean resultAdopted, String fallbackTier) {

    static ReportGenerationOutcome of(String generationMode) {
        if ("LLM".equals(generationMode)) {
            return new ReportGenerationOutcome(true, true, "NONE");
        }
        if ("STATIC".equals(generationMode)) {
            return new ReportGenerationOutcome(false, true, "DETERMINISTIC");
        }
        return null;
    }
}
