package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.fieldvisit.domain.Checklist;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistAnswer;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraft;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftSuggestion;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobEnqueuer;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistAnswerRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftSuggestionRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldPhotoValidator;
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
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * BE-076(S15P31F104-236) 사진 초안을 사용자가 고른 항목에 한 번에 적용한다.
 *
 * <ul>
 *   <li>항목마다 같은 사진 파일로 PHOTO 기록 1건, 관찰문 TEXT 기록 1건을 새로 만든다. 기존 메모는 덮어쓰지 않는다.</li>
 *   <li>{@code complete=true}면 항목을 완료로 바꾼다. 이미 완료된 항목은 처음 완료 시각을 유지한다. false면 완료 상태를 건드리지 않는다.</li>
 *   <li>전체가 한 트랜잭션이다. 항목 하나라도 틀리면 아무것도 바꾸지 않는다.</li>
 *   <li>초안 행을 잠가 같은 초안의 적용이 동시에 와도 하나만 통과한다. 같은 applyRequestId·같은 내용은 처음 결과를 돌려주고,
 *       같은 키에 다른 내용이거나 이미 적용한 초안에 새 키면 409로 막는다.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PhotoDraftApplyService {

    static final int MAX_ENTRIES = 50;

    private final FieldVisitAccessService fieldVisitAccessService;
    private final FieldPhotoValidator fieldPhotoValidator;
    private final FieldPhotoDraftRepository draftRepository;
    private final FieldPhotoDraftSuggestionRepository suggestionRepository;
    private final FieldRecordRepository fieldRecordRepository;
    private final ChecklistRepository checklistRepository;
    private final ChecklistItemRepository checklistItemRepository;
    private final ChecklistAnswerRepository checklistAnswerRepository;
    private final PhotoJobEnqueuer photoJobEnqueuer;
    private final PhotoDraftService photoDraftService;
    private final PhotoDraftAnalysisService draftAnalysisService;

    public record ApplyResult(boolean replayed, PhotoDraftApplyResponse body) {
    }

    @Transactional
    public ApplyResult apply(Long studyId, Long memberId, Long draftId, PhotoDraftApplyRequest request) {
        FieldVisitParticipation participation = fieldVisitAccessService.requireWritableParticipation(
                studyId,
                memberId,
                ErrorCode.FIELD_RECORD_CREATE_FORBIDDEN,
                FieldVisitAccessService.FIELD_RECORD_PARTICIPANT_ENDED_MESSAGE
        );
        Long sessionId = participation.session().getId();
        FieldPhotoDraft draft = draftRepository.findByIdAndSessionIdAndMemberIdForUpdate(draftId, sessionId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_NOT_FOUND));

        String applyRequestId = PhotoDraftService.normalizeUuid(request.applyRequestId());
        List<Entry> entries = normalize(request.entries());
        String fingerprint = FieldRecordFingerprint.ofPhotoDraftApply(
                draft.getId(), entries.stream().map(Entry::fingerprintLine).toList()
        );

        if (draft.isApplied()) {
            if (!applyRequestId.equals(draft.getApplyRequestId())) {
                throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_ALREADY_APPLIED);
            }
            if (!fingerprint.equals(draft.getApplyFingerprint())) {
                throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_APPLY_CONFLICT);
            }
            return new ApplyResult(true, response(draft));
        }
        if (draft.isCanceled()) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_CANCELED);
        }
        // 다른 초안에 이미 쓴 적용 키를 다시 쓰면 막는다(유일 제약보다 먼저 알기 쉽게).
        if (draftRepository.existsByApplyRequestId(applyRequestId)) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_APPLY_CONFLICT);
        }

        fieldPhotoValidator.requireValidFieldPhoto(draft.getPhotoFileId(), memberId, studyId);
        assertFreshSuggestions(draft, request.suggestionVersion(), entries);
        Checklist checklist = checklistRepository.findBySessionIdAndMemberIdForUpdate(sessionId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHECKLIST_NOT_FOUND));
        List<Long> itemIds = entries.stream().map(Entry::checklistItemId).toList();
        List<ChecklistItem> owned = checklistItemRepository.findByIdInAndChecklistId(itemIds, checklist.getId());
        if (owned.size() != itemIds.size()) {
            throw new BusinessException(ErrorCode.CHECKLIST_ITEM_ACCESS_DENIED);
        }

        Instant now = Instant.now();
        Map<Long, ChecklistAnswer> answers = checklistAnswerRepository.findByChecklistItemIdIn(itemIds).stream()
                .collect(Collectors.toMap(ChecklistAnswer::getChecklistItemId, Function.identity()));
        List<ChecklistAnswer> answersToSave = new ArrayList<>();
        for (Entry entry : entries) {
            FieldRecord photo = FieldRecord.createPhoto(
                    sessionId,
                    entry.checklistItemId(),
                    memberId,
                    draft.getPhotoFileId(),
                    newRecordRequestId(),
                    FieldRecordFingerprint.ofPhoto(entry.checklistItemId(), draft.getPhotoFileId()),
                    now
            ).withPhotoDraftSource(draft.getId(), entry.observationId());
            FieldRecord text = FieldRecord.createText(
                    sessionId,
                    entry.checklistItemId(),
                    memberId,
                    entry.text(),
                    newRecordRequestId(),
                    FieldRecordFingerprint.ofText(entry.checklistItemId(), entry.text()),
                    now
            ).withPhotoDraftSource(draft.getId(), entry.observationId());
            FieldRecord savedPhoto = fieldRecordRepository.save(photo);
            fieldRecordRepository.save(text);
            photoJobEnqueuer.onRecordCreated(savedPhoto);

            if (entry.complete()) {
                ChecklistAnswer answer = answers.get(entry.checklistItemId());
                if (answer == null) {
                    answersToSave.add(ChecklistAnswer.create(entry.checklistItemId(), true, now));
                } else if (!answer.isCompleted()) {
                    answer.applyCompletion(true, now);
                    answersToSave.add(answer);
                }
            }
        }
        checklistAnswerRepository.saveAll(answersToSave);
        draft.markApplied(applyRequestId, fingerprint, now);
        // 분석 중에 적용했으면 남은 분석 작업을 멈춘다(늦게 온 결과는 반영하지 않는다).
        draftAnalysisService.onDraftClosed(draft.getId());
        try {
            draftRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            // 같은 적용 키를 다른 초안에 동시에 보낸 경우다. 위 확인을 지나쳐도 유일 제약에서 막힌다.
            throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_APPLY_CONFLICT);
        }
        fieldRecordRepository.flush();
        checklistAnswerRepository.flush();
        log.info("[photo-draft] 적용 · draftId={} · items={}", draft.getId(), entries.size());
        return new ApplyResult(false, response(draft));
    }

    private PhotoDraftApplyResponse response(FieldPhotoDraft draft) {
        return new PhotoDraftApplyResponse(
                draft.getId(),
                draft.getStatus().name(),
                photoDraftService.appliedItems(draft.getId())
        );
    }

    /** 추천을 쓴 항목이 있으면 지금 추천 버전과 같아야 하고, 그 관찰 ID가 지금 추천에 있어야 한다. */
    private void assertFreshSuggestions(FieldPhotoDraft draft, String suggestionVersion, List<Entry> entries) {
        Set<String> usedObservations = entries.stream()
                .map(Entry::observationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (usedObservations.isEmpty()) {
            return;
        }
        if (draft.getSuggestionVersion() == null || !draft.getSuggestionVersion().equals(suggestionVersion)) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_STALE);
        }
        Set<String> current = suggestionRepository.findByDraftIdOrderByDisplayOrderAsc(draft.getId()).stream()
                .map(FieldPhotoDraftSuggestion::getObservationId)
                .collect(Collectors.toSet());
        if (!current.containsAll(usedObservations)) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_STALE);
        }
    }

    private static List<Entry> normalize(List<PhotoDraftApplyRequest.Entry> raw) {
        if (raw.size() > MAX_ENTRIES) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);
        }
        Set<Long> seen = new HashSet<>();
        List<Entry> entries = new ArrayList<>();
        for (PhotoDraftApplyRequest.Entry entry : raw) {
            if (!seen.add(entry.checklistItemId())) {
                throw new BusinessException(ErrorCode.CHECKLIST_ITEM_DUPLICATED);
            }
            String text = entry.observationText() == null ? "" : entry.observationText().trim();
            if (text.isEmpty() || text.length() > FieldRecord.TEXT_CONTENT_MAX_LENGTH) {
                throw new BusinessException(ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);
            }
            String observationId = entry.observationId() == null || entry.observationId().isBlank()
                    ? null
                    : entry.observationId().trim();
            entries.add(new Entry(entry.checklistItemId(), text, observationId, Boolean.TRUE.equals(entry.complete())));
        }
        return entries;
    }

    /**
     * 적용으로 만드는 기록의 키. 멱등은 초안 잠금과 applyRequestId가 맡으므로 무작위로 만든다
     * (예측 가능한 키면 다른 사람이 일반 기록 API로 먼저 차지할 수 있다).
     */
    private static String newRecordRequestId() {
        return UUID.randomUUID().toString();
    }

    private record Entry(Long checklistItemId, String text, String observationId, boolean complete) {
        String fingerprintLine() {
            return checklistItemId + "|" + (observationId == null ? "" : observationId) + "|" + complete + "|" + text;
        }
    }
}
