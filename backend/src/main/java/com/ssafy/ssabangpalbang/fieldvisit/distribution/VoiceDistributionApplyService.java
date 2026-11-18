package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordTranscriptSegment;
import com.ssafy.ssabangpalbang.fieldvisit.domain.VoiceSourceSpan;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordTranscriptSegmentRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldRecordFingerprint;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 사용자가 확인한 음성 분배를 항목별 TEXT 기록으로 한 번에 반영한다(FE-007, S15P31F104-45).
 *
 * <ul>
 *   <li>진행 중인 임장의 본인 참여자만, 본인의 변환 끝난 STT 기록에서만 반영한다(종료 후 409, 기존 기록 쓰기 정책과 같다).</li>
 *   <li>제안 이후 STT 원문이 바뀌었으면 이전 범위를 다시 쓰지 않고 409로 막는다.</li>
 *   <li>기록마다 clientRequestId로 멱등하다. 키가 달라도 같은 녹음·같은 내용(항목·문장·범위)이 이미 있으면
 *       새로 만들지 않는다(응답을 못 받고 화면을 다시 열어 저장한 경우). 출처 STT 행을 잠가 같은 반영이
 *       동시에 와도 한 번만 만든다.</li>
 *   <li>전체가 한 트랜잭션이라 하나라도 틀리면 아무것도 만들지 않는다. 원래 STT 기록은 그대로 둔다.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoiceDistributionApplyService {

    static final int MAX_ENTRIES = 100;
    static final int MAX_SPANS_PER_ENTRY = 50;

    private final FieldVisitAccessService fieldVisitAccessService;
    private final FieldRecordRepository fieldRecordRepository;
    private final FieldRecordTranscriptSegmentRepository transcriptSegmentRepository;
    private final ChecklistItemRepository checklistItemRepository;

    @Transactional
    public VoiceDistributionApplyResponse apply(
            Long studyId,
            Long memberId,
            Long recordId,
            VoiceDistributionApplyRequest request
    ) {
        FieldVisitParticipation participation = fieldVisitAccessService.requireWritableParticipation(
                studyId,
                memberId,
                ErrorCode.FIELD_RECORD_CREATE_FORBIDDEN,
                FieldVisitAccessService.FIELD_RECORD_PARTICIPANT_ENDED_MESSAGE
        );
        Long sessionId = participation.session().getId();

        FieldRecord source = fieldRecordRepository.findByIdAndSessionIdForUpdate(recordId, sessionId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_RECORD_NOT_FOUND));
        if (!memberId.equals(source.getAuthorId())) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_ACCESS_DENIED);
        }
        if (source.getSourceType() != FieldRecordSourceType.STT
                || !source.isSttDone()
                || source.getTextContent() == null
                || source.getTextContent().isBlank()) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_DISTRIBUTION_NOT_READY);
        }
        String sourceVersion = FieldRecordFingerprint.ofSourceText(source.getTextContent());
        if (!sourceVersion.equals(request.sourceVersion())) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_DISTRIBUTION_SOURCE_CHANGED);
        }

        Set<Long> ownedItemIds = checklistItemRepository.findOwnedBySession(sessionId, memberId).stream()
                .map(ChecklistItem::getId)
                .collect(Collectors.toSet());
        SourceText sourceText = sourceText(source);

        List<Draft> drafts = new ArrayList<>();
        Set<String> seenRequestIds = new HashSet<>();
        for (VoiceDistributionApplyRequest.Entry entry : request.entries()) {
            String clientRequestId = normalizeClientRequestId(entry.clientRequestId());
            if (!seenRequestIds.add(clientRequestId)) {
                throw new BusinessException(ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);
            }
            if (!ownedItemIds.contains(entry.checklistItemId())) {
                throw new BusinessException(ErrorCode.CHECKLIST_ITEM_NOT_FOUND);
            }
            String text = entry.textContent() == null ? "" : entry.textContent().trim();
            if (text.isEmpty() || text.length() > FieldRecord.TEXT_CONTENT_MAX_LENGTH) {
                throw new BusinessException(ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);
            }
            List<VoiceSourceSpan> spans = entry.sources().stream()
                    .map(sourceText::toSpan)
                    .toList();
            String fingerprint = FieldRecordFingerprint.ofVoiceDistribution(
                    entry.checklistItemId(), text, source.getId(), sourceVersion, spans
            );
            drafts.add(new Draft(clientRequestId, entry.checklistItemId(), text, spans, fingerprint));
        }

        Instant now = Instant.now();
        List<VoiceDistributionApplyResponse.AppliedRecord> results = new ArrayList<>();
        int created = 0;
        for (Draft draft : drafts) {
            Optional<FieldRecord> existing = fieldRecordRepository.findByClientRequestId(draft.clientRequestId());
            if (existing.isPresent()) {
                assertSameRequest(existing.get(), sessionId, memberId, source.getId(), draft);
                results.add(new VoiceDistributionApplyResponse.AppliedRecord(
                        draft.clientRequestId(), existing.get().getId(), existing.get().getChecklistItemId(), false
                ));
                continue;
            }
            Optional<FieldRecord> sameContent = fieldRecordRepository
                    .findFirstBySourceRecordIdAndRequestFingerprintAndDeletedAtIsNull(
                            source.getId(), draft.fingerprint()
                    );
            if (sameContent.isPresent()) {
                results.add(new VoiceDistributionApplyResponse.AppliedRecord(
                        draft.clientRequestId(), sameContent.get().getId(), sameContent.get().getChecklistItemId(), false
                ));
                continue;
            }
            FieldRecord saved;
            try {
                saved = fieldRecordRepository.saveAndFlush(FieldRecord.createFromVoice(
                        sessionId,
                        draft.checklistItemId(),
                        memberId,
                        draft.text(),
                        source.getId(),
                        sourceVersion,
                        draft.spans(),
                        draft.clientRequestId(),
                        draft.fingerprint(),
                        now
                ));
            } catch (DataIntegrityViolationException exception) {
                // 출처 행 잠금 밖(일반 기록 생성 API)에서 같은 키를 먼저 쓴 경우다. 전체를 되돌린다.
                throw new BusinessException(ErrorCode.FIELD_RECORD_IDEMPOTENCY_KEY_REUSED);
            }
            created++;
            results.add(new VoiceDistributionApplyResponse.AppliedRecord(
                    draft.clientRequestId(), saved.getId(), saved.getChecklistItemId(), true
            ));
        }
        log.info("[voice-distribution] 반영 · recordId={} · created={} · already={}",
                recordId, created, results.size() - created);
        return new VoiceDistributionApplyResponse(source.getId(), created, results.size() - created, results);
    }

    private void assertSameRequest(
            FieldRecord existing,
            Long sessionId,
            Long memberId,
            Long sourceRecordId,
            Draft draft
    ) {
        boolean same = Objects.equals(existing.getSessionId(), sessionId)
                && Objects.equals(existing.getAuthorId(), memberId)
                && Objects.equals(existing.getSourceRecordId(), sourceRecordId)
                && existing.matchesFingerprint(draft.fingerprint());
        if (!same) {
            log.warn("[voice-distribution] clientRequestId 재사용 · clientRequestId={} · memberId={} · sourceRecordId={}",
                    draft.clientRequestId(), memberId, sourceRecordId);
            throw new BusinessException(ErrorCode.FIELD_RECORD_IDEMPOTENCY_KEY_REUSED);
        }
    }

    private SourceText sourceText(FieldRecord source) {
        List<FieldRecordTranscriptSegment> stored =
                transcriptSegmentRepository.findByFieldRecordIdOrderBySeq(source.getId());
        Map<Integer, FieldRecordTranscriptSegment> timesBySeq = new HashMap<>();
        for (FieldRecordTranscriptSegment segment : stored) {
            timesBySeq.putIfAbsent(segment.getSeq(), segment);
        }
        Map<Integer, Integer> lengthBySeq = new HashMap<>();
        for (VoiceDistributionAiRequest.Segment segment : VoiceDistributionService.segments(source, stored)) {
            String text = segment.text();
            lengthBySeq.putIfAbsent(segment.seq(), text.codePointCount(0, text.length()));
        }
        return new SourceText(lengthBySeq, timesBySeq);
    }

    private static String normalizeClientRequestId(String raw) {
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (Exception exception) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);
        }
    }

    private record SourceText(
            Map<Integer, Integer> lengthBySeq,
            Map<Integer, FieldRecordTranscriptSegment> timesBySeq
    ) {
        VoiceSourceSpan toSpan(VoiceDistributionApplyRequest.Span span) {
            Integer length = lengthBySeq.get(span.seq());
            if (length == null || span.charStart() >= span.charEnd() || span.charEnd() > length) {
                throw new BusinessException(ErrorCode.FIELD_RECORD_DISTRIBUTION_SOURCE_INVALID);
            }
            FieldRecordTranscriptSegment segment = timesBySeq.get(span.seq());
            return new VoiceSourceSpan(
                    span.seq(),
                    span.charStart(),
                    span.charEnd(),
                    segment == null ? null : segment.getStartMs(),
                    segment == null ? null : segment.getEndMs()
            );
        }
    }

    private record Draft(
            String clientRequestId,
            Long checklistItemId,
            String text,
            List<VoiceSourceSpan> spans,
            String fingerprint
    ) {
    }
}
