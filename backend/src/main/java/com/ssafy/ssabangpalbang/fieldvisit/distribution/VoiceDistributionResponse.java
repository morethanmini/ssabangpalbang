package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import java.util.List;

/**
 * 음성 기록의 체크리스트 분배 제안(AI-008). 저장하지 않는 제안이며, 반영은 FE-007에서 사용자가 고른 뒤 한다.
 *
 * @param recordId        STT 현장 기록 id
 * @param checklistItemId 녹음할 때 고른 항목
 * @param spans           문장 단위 구간(원문 순서). 미분류도 빠짐없이 포함한다
 * @param segmentsAvailable 받아쓰기 구간(AI-007)이 있으면 true. false면 전체 문장을 시각 없이 나눈 것이다
 * @param model           분류에 쓴 임베딩 모델
 * @param sourceVersion   제안을 만든 STT 문장의 버전. 반영(FE-007) 요청에 그대로 보내면, 그 사이 원문이 바뀐 경우 409로 막는다
 */
public record VoiceDistributionResponse(
        Long recordId,
        Long checklistItemId,
        boolean segmentsAvailable,
        List<Span> spans,
        String model,
        String sourceVersion
) {

    /**
     * @param seq            받아쓰기 구간 순서({@code field_record_transcript_segment.seq}). 구간이 없으면 전체 문장을
     *                       나눈 조각 순서(0부터)
     * @param charStart      그 구간(조각) 문장 안에서의 시작 위치(포함, 코드 포인트 기준)
     * @param charEnd        끝 위치(제외)
     * @param startMs        녹음 시작 기준 밀리초. 구간 시각이 없으면 null
     * @param timeEstimated  한 구간을 여러 문장으로 나눠 시각을 글자 위치로 나눴으면 true
     * @param segmentStartMs 출처 구간의 실제 시작 시각(원문 다시 듣기용). 구간이 없으면 null
     * @param segmentEndMs   출처 구간의 실제 끝 시각
     * @param status         {@code SUGGESTED} 또는 {@code UNCLASSIFIED}
     */
    public record Span(
            int seq,
            int charStart,
            int charEnd,
            String text,
            Integer startMs,
            Integer endMs,
            boolean timeEstimated,
            Integer segmentStartMs,
            Integer segmentEndMs,
            String status,
            List<Candidate> candidates
    ) {
    }

    public record Candidate(Long checklistItemId, String title, double score) {
    }
}
