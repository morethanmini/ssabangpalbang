package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordTranscriptSegment;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordTranscriptSegmentRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldRecordFingerprint;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitReadStatus;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 음성 기록의 문장을 요청자 본인의 체크리스트 항목에 나눠 붙이는 제안(AI-008, S15P31F104-44).
 *
 * <ul>
 *   <li>분류는 AI 서버의 CPU 임베딩으로만 한다. 받아쓴 글은 외부로 나가지 않는다.</li>
 *   <li>후보는 요청자 본인의 그 세션 항목만 보낸다. AI 응답에 다른 id가 섞여도 버린다.</li>
 *   <li>미분류 문장도 그대로 돌려준다. AI 호출 중에는 DB 트랜잭션을 잡지 않는다.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoiceDistributionService {

    static final String SUGGESTED = "SUGGESTED";
    static final String UNCLASSIFIED = "UNCLASSIFIED";
    /** AI 요청 계약(`ai/app/api/voice_distribution.py`)의 글자 수 상한. */
    static final int MAX_ITEM_TEXT = 1_000;
    static final int MAX_SEGMENT_TEXT = 20_000;
    static final int MAX_ITEMS = 500;

    private final FieldVisitAccessService fieldVisitAccessService;
    private final FieldRecordRepository fieldRecordRepository;
    private final FieldRecordTranscriptSegmentRepository transcriptSegmentRepository;
    private final ChecklistItemRepository checklistItemRepository;
    private final VoiceDistributionAiClient aiClient;

    public VoiceDistributionResponse suggest(Long studyId, Long memberId, Long recordId) {
        FieldVisitReadStatus readStatus = fieldVisitAccessService.readRecordStatus(
                studyId, memberId, ErrorCode.FIELD_RECORD_ACCESS_DENIED
        );
        if (!readStatus.isSessionStarted()) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_NOT_FOUND);
        }
        Long sessionId = readStatus.sessionId();
        FieldRecord record = fieldRecordRepository.findByIdAndSessionId(recordId, sessionId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_RECORD_NOT_FOUND));
        if (!memberId.equals(record.getAuthorId())) {
            // 제안 대상은 요청자 본인 항목이라, 다른 사람의 녹음은 분배할 수 없다.
            throw new BusinessException(ErrorCode.FIELD_RECORD_ACCESS_DENIED);
        }
        if (record.getSourceType() != FieldRecordSourceType.STT
                || !FieldRecord.STT_STATUS_DONE.equals(record.getSttStatus())
                || record.getTextContent() == null
                || record.getTextContent().isBlank()) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_DISTRIBUTION_NOT_READY);
        }

        Map<Long, ChecklistItem> ownedItems = checklistItemRepository
                .findOwnedBySession(sessionId, memberId).stream()
                .limit(MAX_ITEMS)
                .collect(Collectors.toMap(ChecklistItem::getId, item -> item, (a, b) -> a, LinkedHashMap::new));
        List<FieldRecordTranscriptSegment> stored =
                transcriptSegmentRepository.findByFieldRecordIdOrderBySeq(record.getId());
        Map<Integer, FieldRecordTranscriptSegment> segmentsBySeq = stored.stream()
                .collect(Collectors.toMap(FieldRecordTranscriptSegment::getSeq, segment -> segment, (a, b) -> a));
        VoiceDistributionAiResponse response;
        try {
            response = aiClient.distribute(new VoiceDistributionAiRequest(
                    segments(record, stored),
                    ownedItems.values().stream()
                            .map(item -> new VoiceDistributionAiRequest.Item(item.getId(), itemText(item)))
                            .toList()
            ));
        } catch (VoiceDistributionUnavailableException exception) {
            if (exception.isRejected()) {
                log.error("[voice-distribution] AI가 요청을 거부함(계약 불일치) · recordId={} · {}",
                        recordId, exception.getMessage());
            } else {
                log.warn("[voice-distribution] AI 호출 실패 · recordId={} · {}", recordId, exception.getMessage());
            }
            throw new BusinessException(ErrorCode.FIELD_RECORD_DISTRIBUTION_UNAVAILABLE);
        }

        List<VoiceDistributionResponse.Span> spans = new ArrayList<>();
        for (VoiceDistributionAiResponse.Span span : response.spans()) {
            if (span == null || span.text() == null || span.seq() == null
                    || span.charStart() == null || span.charEnd() == null) {
                log.warn("[voice-distribution] 형식이 잘못된 구간을 건너뜀 · recordId={}", recordId);
                continue;
            }
            FieldRecordTranscriptSegment source = segmentsBySeq.get(span.seq());
            List<VoiceDistributionResponse.Candidate> candidates = span.candidates() == null
                    ? List.of()
                    : span.candidates().stream()
                    .filter(Objects::nonNull)
                    .filter(candidate -> ownedItems.containsKey(candidate.checklistItemId()))
                    .map(candidate -> new VoiceDistributionResponse.Candidate(
                            candidate.checklistItemId(),
                            ownedItems.get(candidate.checklistItemId()).getTitle(),
                            candidate.score() == null ? 0 : candidate.score()
                    ))
                    .toList();
            boolean suggested = SUGGESTED.equals(span.status()) && !candidates.isEmpty();
            spans.add(new VoiceDistributionResponse.Span(
                    span.seq(),
                    span.charStart(),
                    span.charEnd(),
                    span.text(),
                    span.startMs(),
                    span.endMs(),
                    Boolean.TRUE.equals(span.timeEstimated()),
                    source == null ? null : source.getStartMs(),
                    source == null ? null : source.getEndMs(),
                    suggested ? SUGGESTED : UNCLASSIFIED,
                    suggested ? candidates : List.of()
            ));
        }
        return new VoiceDistributionResponse(
                recordId, record.getChecklistItemId(), !stored.isEmpty(), spans, response.model(),
                FieldRecordFingerprint.ofSourceText(record.getTextContent())
        );
    }

    /** 분배 제안과 반영(FE-007)이 같은 구간·조각 기준을 쓰도록 공유한다. */
    static List<VoiceDistributionAiRequest.Segment> segments(
            FieldRecord record,
            List<FieldRecordTranscriptSegment> stored
    ) {
        if (stored.isEmpty()) {
            // AI-007 이전 기록이나 구간을 보내지 않은 STT는 전체 문장을 시각 없이 보낸다.
            // AI 요청 한 구간 상한을 넘으면 조각으로 나눈다(seq = 조각 순서).
            String text = record.getTextContent();
            List<VoiceDistributionAiRequest.Segment> pieces = new ArrayList<>();
            int start = 0;
            while (start < text.length()) {
                int end = Math.min(text.length(), start + MAX_SEGMENT_TEXT);
                if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
                    end--;
                }
                pieces.add(new VoiceDistributionAiRequest.Segment(pieces.size(), null, null, text.substring(start, end)));
                start = end;
            }
            return pieces;
        }
        return stored.stream()
                .map(segment -> new VoiceDistributionAiRequest.Segment(
                        segment.getSeq(), segment.getStartMs(), segment.getEndMs(), segment.getTextContent()
                ))
                .toList();
    }

    private static String itemText(ChecklistItem item) {
        String text = Stream.of(item.getCategory(), item.getTitle(), item.getSubtitle())
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.joining(" "));
        if (text.codePointCount(0, text.length()) <= MAX_ITEM_TEXT) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, MAX_ITEM_TEXT));
    }
}
