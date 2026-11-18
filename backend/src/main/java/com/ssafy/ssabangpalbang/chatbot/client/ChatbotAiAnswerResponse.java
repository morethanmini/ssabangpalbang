package com.ssafy.ssabangpalbang.chatbot.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * FastAPI 답변 응답이다. 필드 이름은 {@code contracts/ai-009/}의 응답 픽스처와
 * 일치해야 한다. 백엔드는 {@code basisType}을 재판정하지 않고 그대로 저장한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatbotAiAnswerResponse(
        String basisType,
        String basisLabel,
        String answer,
        List<Source> sources,
        Double topSimilarity,
        Boolean fallbackToWeb,
        Generation generation,
        List<Retrieval> retrievals
) {

    /** 기존 AI 응답·테스트 및 순차 배포와 호환한다. 정보 없음은 추정하지 않고 null이다. */
    public ChatbotAiAnswerResponse(String basisType, String basisLabel, String answer,
                                   List<Source> sources, Double topSimilarity, Boolean fallbackToWeb) {
        this(basisType, basisLabel, answer, sources, topSimilarity, fallbackToWeb, null, null);
    }

    public ChatbotAiAnswerResponse(String basisType, String basisLabel, String answer,
                                   List<Source> sources, Double topSimilarity, Boolean fallbackToWeb,
                                   Generation generation) {
        this(basisType, basisLabel, answer, sources, topSimilarity, fallbackToWeb, generation, null);
    }

    /**
     * 답변에 쓴 근거 조회 결과(BE-001 5단계, AI가 줄 때만). {@code kind}는 REPORT·WEB·TRANSACTION,
     * {@code status}는 OK·EMPTY·TIMEOUT·ERROR다. 저장하지 않는다: 이력에 보이려면 별도 저장 필드가 필요하다.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Retrieval(String kind, String status) {
        public boolean failed() {
            return "TIMEOUT".equals(status) || "ERROR".equals(status);
        }

        /** 로그에는 계약에 있는 종류만 남긴다(AI 응답의 임의 문자열을 그대로 남기지 않는다). */
        public boolean knownKind() {
            return "REPORT".equals(kind) || "WEB".equals(kind) || "TRANSACTION".equals(kind);
        }
    }

    public List<Retrieval> retrievalsOrEmpty() {
        return retrievals == null ? List.of() : retrievals.stream().filter(java.util.Objects::nonNull).toList();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Generation(String mode, String provider, String modelName,
                             String modelVersion, String promptVersion) {
    }

    public List<Source> sourcesOrEmpty() {
        return sources == null ? List.of() : sources;
    }

    public boolean hasAnswer() {
        return answer != null && !answer.isBlank();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Source(
            String sourceType,
            Long sourceId,
            Long reportId,
            String title,
            String sectionLabel,
            String url,
            String sourceAt,
            TransactionFilter transactionFilter
    ) {
    }

    /**
     * 실거래 출처(REAL_ESTATE_TRANSACTION)가 요약한 조건이다. 실거래 목록 API
     * {@code GET /apartments/{id}/transactions}의 같은 이름 파라미터로 그대로 쓴다.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TransactionFilter(Double exclusiveArea, String fromDate) {
    }
}
