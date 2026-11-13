package com.ssafy.ssabangpalbang.report.domain;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 리포트 요약을 누가 썼는지(AI-014). 화면·TTS·커뮤니티 글이 고정 요약 원문을 그대로 보이지 않게
 * 이 값 하나로 판단한다.
 *
 * <ul>
 *   <li>{@code AI}: Worker가 LLM 결과를 저장했다({@code report.generation_json.mode = LLM}).</li>
 *   <li>{@code STATIC}: 쓸 수 있는 의견이 없어 AI를 부르지 않고 고정 요약을 저장했다
 *       ({@code mode = STATIC}).</li>
 *   <li>{@code UNKNOWN}: 생성 방식 기록이 없는 리포트(AI-014 2단계 이전 Worker).</li>
 * </ul>
 *
 * <p>생성 방식 기록이 없는 옛 리포트만 요약이 AI 서버 고정 요약
 * ({@code ai/app/services/report_generation.py INSUFFICIENT_REPORT_SUMMARY})과 같은지로
 * {@code STATIC}을 판정한다. 화면은 문장을 비교하지 않고 이 값만 쓴다.</p>
 */
public enum ReportSummarySource {
    AI,
    STATIC,
    UNKNOWN;

    /** AI 서버 고정 요약 원문. 바꾸면 이전 리포트를 위해 옛 문장도 함께 둔다. */
    static final String LEGACY_STATIC_SUMMARY =
            "현장 기록에서 분석 가능한 의견이 부족하여 스터디원 의견을 충분히 분석하지 못했습니다. "
                    + "체크리스트 통계만 반영했으며, 구체적인 의견이 포함된 추가 TEXT·STT 기록이 필요합니다.";

    public static ReportSummarySource of(String generationMode, String summary) {
        if ("LLM".equals(generationMode)) {
            return AI;
        }
        if ("STATIC".equals(generationMode)) {
            return STATIC;
        }
        if (summary != null && LEGACY_STATIC_SUMMARY.equals(summary.strip())) {
            return STATIC;
        }
        return UNKNOWN;
    }

    public static ReportSummarySource of(JsonNode generationJson, String summary) {
        JsonNode mode = generationJson == null ? null : generationJson.get("mode");
        return of(mode != null && mode.isTextual() ? mode.textValue() : null, summary);
    }

    public boolean isStatic() {
        return this == STATIC;
    }
}
