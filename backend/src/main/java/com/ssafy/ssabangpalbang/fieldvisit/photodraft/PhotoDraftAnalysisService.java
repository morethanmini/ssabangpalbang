package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalog;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogItem;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogLoader;
import com.ssafy.ssabangpalbang.fieldvisit.domain.Checklist;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraft;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftAnalysisState;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftObservation;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftSuggestion;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutbox;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka.PhotoJobRequestMessage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka.PhotoJobResultMessage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobOutboxRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobIdGenerator;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobProperties;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftObservationRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftSuggestionRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldSessionRepository;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * BE-076(S15P31F104-236) 2단계: 사진 초안을 사진 작업 큐로 분석한다(AI-004 관찰 → AI-005 항목 추천).
 *
 * <p>관찰문은 {@code field_photo_draft_observation}에 저장해 항목 추천 요청을 만든다. AI는 제안만 하고, 확정은 사용자가
 * 일괄 적용으로 한다. 적용·취소된 초안에는 늦게 온 결과를 반영하지 않는다. 어느 단계든 실패하면 초안은 READY + FAILED이며
 * 기본 항목을 채우지 않는다.</p>
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(PhotoDraftAnalysisProperties.class)
public class PhotoDraftAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(PhotoDraftAnalysisService.class);
    private static final Set<String> UNCERTAINTIES = Set.of("LOW", "MEDIUM", "HIGH");
    /** 전체 목록 항목의 evidenceTypes 값 중 "사진으로 기록할 수 있음". */
    private static final String PHOTO_EVIDENCE = "PHOTO";
    /** 전체 목록 추천은 새 항목 추가로 이어지므로 더 엄격하게: 최대 3개, 근거가 약한 HIGH는 버린다(AI 규칙과 같음). */
    static final int MAX_CATALOG_SUGGESTIONS = 3;

    private final PhotoDraftAnalysisProperties properties;
    private final PhotoJobProperties photoJobProperties;
    private final FieldPhotoDraftRepository draftRepository;
    private final FieldPhotoDraftObservationRepository observationRepository;
    private final FieldPhotoDraftSuggestionRepository suggestionRepository;
    private final FieldSessionRepository fieldSessionRepository;
    private final ChecklistRepository checklistRepository;
    private final ChecklistItemRepository checklistItemRepository;
    private final ChecklistCatalogLoader catalogLoader;
    private final FileMetaRepository fileMetaRepository;
    private final PhotoJobRepository photoJobRepository;
    private final PhotoJobOutboxRepository outboxRepository;
    private final PhotoJobIdGenerator idGenerator;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** 분석을 켜 두었고 사진 작업 큐도 켜져 있을 때만 분석한다. */
    public boolean isEnabled() {
        return properties.enabled() && photoJobProperties.enabled();
    }

    /**
     * 막 만든 초안을 분석 중으로 바꾸고 관찰(AI-004) 작업을 넣는다. 초안 저장과 별도 트랜잭션이라, 여기서 실패하면
     * 초안은 READY + NOT_RUN으로 남아 사용자가 직접 항목을 고른다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void start(Long draftId) {
        FieldPhotoDraft draft = draftRepository.findByIdForUpdate(draftId).orElse(null);
        if (draft == null || !isEnabled()
                || draft.getAnalysisState() != FieldPhotoDraftAnalysisState.NOT_RUN || draft.isApplied()
                || draft.isCanceled()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        FileMeta photo = requirePhoto(draft.getPhotoFileId());
        draft.startAnalysis(now.toInstant());
        PhotoJob job = photoJobRepository.save(PhotoJob.createForDraft(
                idGenerator.generate(),
                draft.getId(),
                draft.getMemberId(),
                studyIdOf(draft),
                photo.getId(),
                PhotoJobStage.OBSERVATION,
                now
        ));
        // GPU 워커가 폴링으로 맡아 간다(Kafka 없음). 대기 시간 제한은 이 시각부터 재므로 워커가 없어도 초안이 멈추지 않는다.
        job.recordDispatched(now);
    }

    /** 관찰 결과: 관찰문을 저장하고 항목 추천(AI-005) 작업을 넣는다. 관찰문이 없으면 추천 없이 끝낸다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onObservationCompleted(PhotoJob job, PhotoJobResultMessage.Observation result) {
        FieldPhotoDraft draft = lockAnalyzingDraft(job);
        if (draft == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        observationRepository.deleteByDraftId(draft.getId());
        suggestionRepository.deleteByDraftId(draft.getId());
        Map<String, String> observations = new LinkedHashMap<>();
        for (PhotoJobResultMessage.ObservationItem item : result.observations()) {
            observations.putIfAbsent(item.observationId(), item.text());
        }
        List<FieldPhotoDraftObservation> saved = new ArrayList<>();
        int order = 0;
        for (Map.Entry<String, String> entry : observations.entrySet()) {
            saved.add(FieldPhotoDraftObservation.of(draft.getId(), entry.getKey(), entry.getValue(), order++));
        }
        observationRepository.saveAll(saved);

        List<ChecklistItem> candidates = candidates(draft);
        // 전체 목록 추천이 켜져 있으면 내 체크리스트 후보가 없어도 목록 후보만으로 추천한다(AI가 2차만 돈다).
        List<ChecklistCatalogItem> catalogCandidates = properties.catalogSuggestionEnabled()
                ? catalogCandidates(candidates).stream().limit(properties.maxCatalogCandidates()).toList()
                : List.of();
        if (saved.isEmpty() || (candidates.isEmpty() && catalogCandidates.isEmpty())) {
            draft.finishAnalysis(stateOf(result.state()), null, now.toInstant());
            return;
        }
        FileMeta photo = requirePhoto(draft.getPhotoFileId());
        PhotoJob suggestionJob = photoJobRepository
                .findByDraftIdAndStageForUpdate(draft.getId(), PhotoJobStage.ITEM_SUGGESTION)
                .map(existing -> {
                    // 같은 초안의 관찰이 다시 끝난 경우(관찰 재시도): 예전 attempt 결과는 무시되고 새로 추천한다.
                    existing.restartDraftAnalysis(now);
                    return existing;
                })
                .orElseGet(() -> photoJobRepository.save(PhotoJob.createForDraft(
                        idGenerator.generate(),
                        draft.getId(),
                        draft.getMemberId(),
                        job.getStudyId(),
                        photo.getId(),
                        PhotoJobStage.ITEM_SUGGESTION,
                        now
                )));
        Map<String, Object> payload = new LinkedHashMap<>();
        if (properties.catalogSuggestionEnabled()) {
            payload.put("schemaVersion", PhotoJobRequestMessage.CATALOG_SUGGESTION_SCHEMA_VERSION);
        }
        payload.put("draftId", draft.getId());
        payload.put("photoVersion", photoVersion(photo));
        payload.put("observations", saved.stream()
                .map(o -> Map.of("observationId", o.getObservationId(), "text", o.getObservationText()))
                .toList());
        payload.put("candidates", candidates.stream().map(PhotoDraftAnalysisService::candidate).toList());
        if (properties.catalogSuggestionEnabled()) {
            payload.put("catalogCandidates", catalogCandidates.stream()
                    .map(PhotoDraftAnalysisService::catalogCandidate)
                    .toList());
        }
        enqueue(suggestionJob, photo, payload, now);
    }

    /**
     * 항목 추천 결과: 후보 항목·저장한 관찰문 안의 제안만 저장한다. 벗어난 제안은 버리고 로그에는 ID·개수만 남긴다.
     * 같은 항목 중복은 첫 번째만 쓴다. 전체 목록 제안({@code itemCode})은 내 체크리스트에 같은 제목이 없는 활성 항목만,
     * HIGH를 빼고 최대 3개, 관찰문당 1개이며 1차 제안에 쓴 관찰문에는 붙이지 않는다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onSuggestionCompleted(PhotoJob job, PhotoJobResultMessage.Suggestion result) {
        FieldPhotoDraft draft = lockAnalyzingDraft(job);
        if (draft == null) {
            return;
        }
        Set<String> observationIds = new HashSet<>();
        observationRepository.findByDraftIdOrderByDisplayOrderAsc(draft.getId())
                .forEach(o -> observationIds.add(o.getObservationId()));
        List<ChecklistItem> candidates = candidates(draft);
        Set<Long> candidateIds = new HashSet<>();
        candidates.forEach(item -> candidateIds.add(item.getId()));

        List<FieldPhotoDraftSuggestion> saved = new ArrayList<>();
        Set<String> usedObservations = new HashSet<>();
        Set<Long> usedItems = new HashSet<>();
        List<PhotoJobResultMessage.SuggestionItem> catalogItems = new ArrayList<>();
        int dropped = 0;
        for (PhotoJobResultMessage.SuggestionItem item : result.suggestions()) {
            if (item.checklistItemId() == null && item.itemCode() != null && Boolean.FALSE.equals(item.inChecklist())) {
                catalogItems.add(item);
                continue;
            }
            boolean valid = item.checklistItemId() != null && item.itemCode() == null
                    && !Boolean.FALSE.equals(item.inChecklist())
                    && observationIds.contains(item.observationId())
                    && candidateIds.contains(item.checklistItemId())
                    && UNCERTAINTIES.contains(item.uncertainty());
            // 1차는 관찰문 하나를 여러 항목에 붙일 수 있다(곰팡이 → 습기·외벽).
            if (!valid || !usedItems.add(item.checklistItemId())) {
                dropped++;
                continue;
            }
            usedObservations.add(item.observationId());
            saved.add(FieldPhotoDraftSuggestion.of(
                    draft.getId(),
                    item.observationId(),
                    item.checklistItemId(),
                    item.observationText(),
                    item.reason(),
                    item.uncertainty(),
                    saved.size()
            ));
        }
        Set<String> catalogCodes = catalogItems.isEmpty() ? Set.of() : catalogCandidates(candidates).stream()
                .map(ChecklistCatalogItem::itemCode)
                .collect(Collectors.toSet());
        Set<String> usedCodes = new HashSet<>();
        int catalogSaved = 0;
        for (PhotoJobResultMessage.SuggestionItem item : catalogItems) {
            boolean valid = observationIds.contains(item.observationId())
                    && catalogCodes.contains(item.itemCode())
                    && UNCERTAINTIES.contains(item.uncertainty())
                    && !"HIGH".equals(item.uncertainty());
            if (!valid || catalogSaved >= MAX_CATALOG_SUGGESTIONS
                    || usedObservations.contains(item.observationId()) || !usedCodes.add(item.itemCode())) {
                dropped++;
                continue;
            }
            usedObservations.add(item.observationId());
            catalogSaved++;
            saved.add(FieldPhotoDraftSuggestion.ofCatalog(
                    draft.getId(),
                    item.observationId(),
                    item.itemCode(),
                    item.observationText(),
                    item.reason(),
                    item.uncertainty(),
                    saved.size()
            ));
        }
        if (dropped > 0) {
            log.warn("사진 초안 항목 추천 일부를 버렸습니다. draftId={}, jobId={}, received={}, dropped={}",
                    draft.getId(), job.getJobId(), result.suggestions().size(), dropped);
        }
        suggestionRepository.deleteByDraftId(draft.getId());
        suggestionRepository.saveAll(saved);
        draft.finishAnalysis(
                stateOf(result.state()),
                saved.isEmpty() ? null : suggestionVersion(saved),
                OffsetDateTime.now(clock).toInstant()
        );
    }

    /** 분석 단계가 실패했다(워커 실패·시간 초과·발행 실패). 분석 중인 초안만 READY + FAILED로 바꾼다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onJobFailed(PhotoJob job) {
        FieldPhotoDraft draft = lockAnalyzingDraft(job);
        if (draft != null) {
            draft.failAnalysis(job.getFailCode(), OffsetDateTime.now(clock).toInstant());
        }
    }

    /** 초안을 적용·취소하면 남은 분석 작업을 취소한다. 호출자가 초안을 잠근 트랜잭션에서 실행된다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onDraftClosed(Long draftId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        for (PhotoJob job : photoJobRepository.findByDraftIdForUpdate(draftId)) {
            if (job.isCancelable()) {
                job.cancel(now);
            }
        }
    }

    private FieldPhotoDraft lockAnalyzingDraft(PhotoJob job) {
        if (!job.isDraftJob()) {
            throw new IllegalArgumentException("not a draft analysis job: " + job.getJobId());
        }
        FieldPhotoDraft draft = draftRepository.findByIdForUpdate(job.getDraftId()).orElse(null);
        if (draft == null || !draft.isAnalyzing()) {
            log.info("분석 중이 아닌 사진 초안의 결과를 무시합니다. draftId={}, jobId={}, stage={}",
                    job.getDraftId(), job.getJobId(), job.getStage());
            return null;
        }
        return draft;
    }

    private void enqueue(PhotoJob job, FileMeta photo, Map<String, Object> payload, OffsetDateTime now) {
        outboxRepository.save(PhotoJobOutbox.pending(
                job.getId(),
                new PhotoJobDispatchCommand(
                        job.getJobId(),
                        job.getAttemptNo(),
                        job.getStage(),
                        photo.getId(),
                        photo.getS3Key(),
                        photo.getContentType() == null || photo.getContentType().isBlank()
                                ? "application/octet-stream"
                                : photo.getContentType(),
                        toJson(payload)
                ),
                now
        ));
    }

    private List<ChecklistItem> candidates(FieldPhotoDraft draft) {
        return checklistRepository.findBySessionIdAndMemberId(draft.getSessionId(), draft.getMemberId())
                .map(Checklist::getId)
                .map(checklistItemRepository::findByChecklistIdOrderByDisplayOrderAsc)
                .map(items -> items.stream().limit(properties.maxCandidates()).toList())
                .orElse(List.of());
    }

    /**
     * 전체 목록의 활성 항목 중 사진으로 기록할 수 있고(evidenceTypes에 PHOTO) 내 체크리스트에 같은 제목이 없는 것.
     * 보낼 후보와 돌아온 제안 검증에 같이 쓴다. 목록을 못 읽으면 빈 목록(1차 추천만 동작).
     *
     * <p>거리·시간·소리처럼 사진으로 답할 수 없는 항목(v3 목록 300개 중 74개)은 사진 추천 후보에서 뺀다.
     * 2026-11-06 실험에서 "조용할 것 같음" → '학교·놀이터 소음' 같은 엉뚱한 연결이 이 항목들에서 나왔다.
     */
    private List<ChecklistCatalogItem> catalogCandidates(List<ChecklistItem> myItems) {
        Set<String> myTitles = myItems.stream().map(item -> item.getTitle().trim()).collect(Collectors.toSet());
        return catalogLoader.get()
                .map(ChecklistCatalog::items)
                .orElse(List.of())
                .stream()
                .filter(ChecklistCatalogItem::isActiveFlag)
                .filter(item -> item.evidenceTypesOrEmpty().contains(PHOTO_EVIDENCE))
                .filter(item -> item.title() != null && !myTitles.contains(item.title().trim()))
                .toList();
    }

    /** 조회 때 전체 목록 제안에 제목·분류를 붙이려고 쓴다. */
    public Optional<ChecklistCatalogItem> catalogItem(String itemCode) {
        return catalogLoader.get().flatMap(catalog -> catalog.findByItemCode(itemCode));
    }

    private static Map<String, Object> catalogCandidate(ChecklistCatalogItem item) {
        Map<String, Object> candidate = new LinkedHashMap<>();
        candidate.put("itemCode", item.itemCode());
        candidate.put("category", item.categoryTitle());
        candidate.put("question", item.title());
        return candidate;
    }

    private static Map<String, Object> candidate(ChecklistItem item) {
        Map<String, Object> candidate = new LinkedHashMap<>();
        candidate.put("checklistItemId", item.getId());
        candidate.put("category", item.getCategory());
        candidate.put("question", item.getTitle());
        return candidate;
    }

    private Long studyIdOf(FieldPhotoDraft draft) {
        return fieldSessionRepository.findById(draft.getSessionId())
                .map(FieldSession::getStudyId)
                .orElseThrow(() -> new IllegalStateException("사진 초안의 세션이 없습니다. draftId=" + draft.getId()));
    }

    private FileMeta requirePhoto(Long fileId) {
        return fileMetaRepository.findById(fileId)
                .orElseThrow(() -> new IllegalStateException("사진 파일이 없습니다. fileId=" + fileId));
    }

    /** 업로드 확인 때 받은 불변 사진의 etag. 없으면 파일 ID로 대신한다. */
    static String photoVersion(FileMeta photo) {
        String etag = photo.getContentEtag();
        return etag == null || etag.isBlank() ? "file-" + photo.getId() : etag;
    }

    private static FieldPhotoDraftAnalysisState stateOf(PhotoJobResultMessage.AnalysisState state) {
        return state == PhotoJobResultMessage.AnalysisState.FALLBACK
                ? FieldPhotoDraftAnalysisState.FALLBACK
                : FieldPhotoDraftAnalysisState.SUCCEEDED;
    }

    /** 저장한 제안 목록의 SHA-256(관찰 ID·항목 ID 또는 목록 코드·관찰문 순서대로). 오래된 제안으로 적용하는 것을 막는다. */
    static String suggestionVersion(List<FieldPhotoDraftSuggestion> suggestions) {
        StringBuilder canonical = new StringBuilder();
        for (FieldPhotoDraftSuggestion suggestion : suggestions) {
            canonical.append(suggestion.getObservationId()).append('\u001f')
                    .append(suggestion.isInChecklist()
                            ? String.valueOf(suggestion.getChecklistItemId())
                            : "code:" + suggestion.getItemCode()).append('\u001f')
                    .append(suggestion.getObservationText()).append('\u001e');
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", exception);
        }
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("사진 초안 분석 요청 직렬화에 실패했습니다.", exception);
        }
    }
}
