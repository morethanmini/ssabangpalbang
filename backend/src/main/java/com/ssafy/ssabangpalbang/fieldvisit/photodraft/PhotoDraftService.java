package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistAnswer;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraft;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftSuggestion;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistAnswerRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftSuggestionRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldPhotoValidator;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitReadStatus;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * BE-076(S15P31F104-236) 사진 초안 접수·조회·취소. 적용은 {@link PhotoDraftApplyService}.
 *
 * <p>AI 분석(관찰 → 항목 추천)을 켜 두었으면 접수 때 분석 작업을 넣고 ANALYZING으로 돌려준다({@link PhotoDraftAnalysisService}).
 * 꺼져 있으면 바로 READY이고 추천은 빈 목록이다. 사용자는 언제든 직접 항목을 골라 적용할 수 있다.</p>
 */
@Service
@RequiredArgsConstructor
public class PhotoDraftService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Logger log = LoggerFactory.getLogger(PhotoDraftService.class);

    private final FieldVisitAccessService fieldVisitAccessService;
    private final FieldPhotoValidator fieldPhotoValidator;
    private final FieldPhotoDraftRepository draftRepository;
    private final FieldPhotoDraftSuggestionRepository suggestionRepository;
    private final FieldRecordRepository fieldRecordRepository;
    private final ChecklistAnswerRepository checklistAnswerRepository;
    private final PhotoDraftAnalysisService draftAnalysisService;

    public record CreateResult(boolean created, PhotoDraftResponse body) {
    }

    /**
     * 같은 clientRequestId·같은 사진이면 기존 초안을 돌려준다. 같은 키에 다른 사진이면 400.
     * 키가 달라도 같은 사진의 취소하지 않은 초안이 있으면 그 초안을 돌려준다(응답을 못 받고 다시 접수한 경우).
     */
    public CreateResult create(Long studyId, Long memberId, PhotoDraftCreateRequest request) {
        FieldVisitParticipation participation = fieldVisitAccessService.requireWritableParticipation(
                studyId,
                memberId,
                ErrorCode.FIELD_RECORD_CREATE_FORBIDDEN,
                FieldVisitAccessService.FIELD_RECORD_PARTICIPANT_ENDED_MESSAGE
        );
        Long sessionId = participation.session().getId();
        String clientRequestId = normalizeUuid(request.clientRequestId());
        FileMeta photo = fieldPhotoValidator.requireValidFieldPhoto(request.photoFileId(), memberId, studyId);

        var existing = draftRepository.findByClientRequestId(clientRequestId);
        if (existing.isPresent()) {
            return new CreateResult(false, toResponse(assertSameDraft(existing.get(), sessionId, memberId, photo)));
        }
        var samePhoto = draftRepository.findActiveByPhoto(sessionId, memberId, photo.getId());
        if (samePhoto.isPresent()) {
            return new CreateResult(false, toResponse(samePhoto.get()));
        }
        try {
            FieldPhotoDraft saved = draftRepository.saveAndFlush(
                    FieldPhotoDraft.create(sessionId, memberId, photo.getId(), clientRequestId, Instant.now())
            );
            return new CreateResult(true, toResponse(startAnalysis(saved)));
        } catch (DataIntegrityViolationException exception) {
            var sameKey = draftRepository.findByClientRequestId(clientRequestId);
            if (sameKey.isPresent()) {
                return new CreateResult(false, toResponse(assertSameDraft(sameKey.get(), sessionId, memberId, photo)));
            }
            FieldPhotoDraft raced = draftRepository.findActiveByPhoto(sessionId, memberId, photo.getId())
                    .orElseThrow(() -> exception);
            return new CreateResult(false, toResponse(raced));
        }
    }

    /** 분석을 켜 두었으면 분석을 시작한다. 실패해도 초안은 READY로 남아 직접 고를 수 있으므로 접수는 성공시킨다. */
    private FieldPhotoDraft startAnalysis(FieldPhotoDraft saved) {
        if (!draftAnalysisService.isEnabled()) {
            return saved;
        }
        try {
            draftAnalysisService.start(saved.getId());
        } catch (RuntimeException exception) {
            log.warn("사진 초안 분석을 시작하지 못했습니다. draftId={}", saved.getId(), exception);
        }
        return draftRepository.findById(saved.getId()).orElse(saved);
    }

    @Transactional(readOnly = true)
    public PhotoDraftResponse get(Long studyId, Long memberId, Long draftId) {
        FieldVisitReadStatus status = fieldVisitAccessService.readRecordStatus(
                studyId, memberId, ErrorCode.FIELD_RECORD_ACCESS_DENIED
        );
        if (!status.isSessionStarted()) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_NOT_FOUND);
        }
        FieldPhotoDraft draft = draftRepository.findByIdAndSessionIdAndMemberId(draftId, status.sessionId(), memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_NOT_FOUND));
        return toResponse(draft);
    }

    /** 적용 전이면 취소한다. 이미 취소했으면 그대로 돌려준다. */
    @Transactional
    public PhotoDraftResponse cancel(Long studyId, Long memberId, Long draftId) {
        FieldVisitParticipation participation = fieldVisitAccessService.requireWritableParticipation(
                studyId,
                memberId,
                ErrorCode.FIELD_RECORD_CREATE_FORBIDDEN,
                FieldVisitAccessService.FIELD_RECORD_PARTICIPANT_ENDED_MESSAGE
        );
        FieldPhotoDraft draft = draftRepository
                .findByIdAndSessionIdAndMemberIdForUpdate(draftId, participation.session().getId(), memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_NOT_FOUND));
        if (draft.isApplied()) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_ALREADY_APPLIED);
        }
        draft.cancel(Instant.now());
        draftAnalysisService.onDraftClosed(draft.getId());
        return toResponse(draft);
    }

    PhotoDraftResponse toResponse(FieldPhotoDraft draft) {
        List<PhotoDraftResponse.Suggestion> suggestions = suggestionRepository
                .findByDraftIdOrderByDisplayOrderAsc(draft.getId()).stream()
                .map(this::toSuggestion)
                .toList();
        return new PhotoDraftResponse(
                draft.getId(),
                draft.getStatus().name(),
                draft.getPhotoFileId(),
                new PhotoDraftResponse.Analysis(draft.getAnalysisState().name(), draft.getAnalysisFailCode()),
                draft.getSuggestionVersion(),
                suggestions,
                draft.isApplied() ? appliedItems(draft.getId()) : List.of(),
                toOffset(draft.getCreatedAt()),
                toOffset(draft.getAppliedAt())
        );
    }

    /**
     * 적용으로 만든 PHOTO·TEXT 기록을 항목별로 묶는다. 재요청 때도 쓰며, 그 사이 기록을 옮기거나 지우거나 완료를 풀었으면
     * 지금 상태를 보여 준다(지운 기록은 빠진다).
     */
    List<PhotoDraftApplyResponse.AppliedItem> appliedItems(Long draftId) {
        Map<Long, Long[]> recordIdsByItem = new LinkedHashMap<>();
        for (FieldRecord record : fieldRecordRepository.findBySourcePhotoDraftIdAndDeletedAtIsNullOrderByIdAsc(draftId)) {
            Long[] ids = recordIdsByItem.computeIfAbsent(record.getChecklistItemId(), ignored -> new Long[2]);
            if (record.getSourceType() == FieldRecordSourceType.PHOTO) {
                ids[0] = record.getId();
            } else {
                ids[1] = record.getId();
            }
        }
        Set<Long> completed = checklistAnswerRepository.findByChecklistItemIdIn(List.copyOf(recordIdsByItem.keySet()))
                .stream()
                .filter(ChecklistAnswer::isCompleted)
                .map(ChecklistAnswer::getChecklistItemId)
                .collect(Collectors.toSet());
        List<PhotoDraftApplyResponse.AppliedItem> items = new ArrayList<>();
        recordIdsByItem.forEach((itemId, ids) -> items.add(
                new PhotoDraftApplyResponse.AppliedItem(itemId, ids[0], ids[1], completed.contains(itemId))
        ));
        return items;
    }

    private static FieldPhotoDraft assertSameDraft(
            FieldPhotoDraft existing,
            Long sessionId,
            Long memberId,
            FileMeta photo
    ) {
        boolean same = Objects.equals(existing.getSessionId(), sessionId)
                && Objects.equals(existing.getMemberId(), memberId)
                && Objects.equals(existing.getPhotoFileId(), photo.getId());
        if (!same) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_IDEMPOTENCY_KEY_REUSED);
        }
        return existing;
    }

    private PhotoDraftResponse.Suggestion toSuggestion(FieldPhotoDraftSuggestion suggestion) {
        // 목록 항목 제목·분류는 저장하지 않고 조회 때 붙인다. 목록에서 사라졌으면 null로 둔다.
        var catalogItem = suggestion.isInChecklist()
                ? java.util.Optional.<com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogItem>empty()
                : draftAnalysisService.catalogItem(suggestion.getItemCode());
        return new PhotoDraftResponse.Suggestion(
                suggestion.getObservationId(),
                suggestion.isInChecklist(),
                suggestion.getChecklistItemId(),
                suggestion.getItemCode(),
                catalogItem.map(item -> item.categoryTitle()).orElse(null),
                catalogItem.map(item -> item.title()).orElse(null),
                suggestion.getObservationText(),
                suggestion.getReason(),
                suggestion.getUncertainty()
        );
    }

    static String normalizeUuid(String raw) {
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (Exception exception) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);
        }
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : instant.atZone(SEOUL).toOffsetDateTime();
    }
}
