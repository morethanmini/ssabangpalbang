package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutbox;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobOutboxRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldSessionRepository;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * PHOTO 현장 기록의 생성·사진 교체·삭제에 맞춰 사진 작업을 만들거나 정리한다.
 *
 * <p>호출자의 트랜잭션 안에서 작업과 발행 대기열을 함께 저장하므로, 기록은
 * 저장됐는데 작업이 빠지는 일이 없다.</p>
 */
@Component
@RequiredArgsConstructor
public class PhotoJobEnqueuer {

    static final PhotoJobStage FIRST_STAGE = PhotoJobStage.QUALITY_CHECK;
    static final String UNKNOWN_CONTENT_TYPE = "application/octet-stream";

    private final PhotoJobRepository photoJobRepository;
    private final FieldRecordRepository fieldRecordRepository;
    private final PhotoJobOutboxRepository outboxRepository;
    private final FieldSessionRepository fieldSessionRepository;
    private final FileMetaRepository fileMetaRepository;
    private final PhotoJobIdGenerator idGenerator;
    private final PhotoJobProperties properties;
    private final Clock clock;

    @Transactional
    public void onRecordCreated(FieldRecord record) {
        if (!properties.enabled() || !isPhoto(record)) {
            return;
        }
        // BE-076: 사진 초안으로 여러 항목에 같은 사진을 붙이면 품질 점검은 한 번만 한다.
        if (findJob(record, false).isPresent()) {
            return;
        }
        createJob(record, OffsetDateTime.now(clock));
    }

    /**
     * 이 기록의 품질 점검 작업. 자기 작업이 없으면 같은 사진 초안·같은 사진으로 만든 다른 기록의 작업을 함께 쓴다.
     */
    @Transactional(readOnly = true)
    public Optional<PhotoJob> findJob(FieldRecord record) {
        return findJob(record, false);
    }

    /** {@link #findJob(FieldRecord)}와 같되 작업 행을 잠근다. */
    @Transactional
    public Optional<PhotoJob> findJobForUpdate(FieldRecord record) {
        return findJob(record, true);
    }

    private Optional<PhotoJob> findJob(FieldRecord record, boolean forUpdate) {
        Optional<PhotoJob> own = forUpdate
                ? photoJobRepository.findByFieldRecordIdAndStageForUpdate(record.getId(), FIRST_STAGE)
                : photoJobRepository.findByFieldRecordIdAndStage(record.getId(), FIRST_STAGE);
        if (own.isPresent() || record.getSourcePhotoDraftId() == null || record.getPhotoFileId() == null) {
            return own;
        }
        List<Long> siblingIds = fieldRecordRepository
                .findLivePhotoSiblings(record.getSourcePhotoDraftId(), record.getPhotoFileId()).stream()
                .map(FieldRecord::getId)
                .filter(id -> !id.equals(record.getId()))
                .toList();
        if (siblingIds.isEmpty()) {
            return Optional.empty();
        }
        List<PhotoJob> shared = forUpdate
                ? photoJobRepository.findByFieldRecordIdInAndStageForUpdate(siblingIds, FIRST_STAGE)
                : photoJobRepository.findByFieldRecordIdInAndStage(siblingIds, FIRST_STAGE);
        return shared.stream()
                .filter(job -> job.getPhotoFileId().equals(record.getPhotoFileId()))
                .findFirst();
    }

    /** 작업을 가진 기록에서 떨어질 때, 같은 사진을 쓰는 다른 살아 있는 기록이 있으면 그 기록에 넘긴다. */
    private boolean handOverToSibling(PhotoJob job, FieldRecord leaving, OffsetDateTime now) {
        if (leaving.getSourcePhotoDraftId() == null) {
            return false;
        }
        // 같은 시간에 다른 기록이 지워져도 지워진 기록에 넘기지 않도록 잠근 뒤 고른다.
        List<Long> candidates = fieldRecordRepository
                .findLivePhotoSiblingsForUpdate(leaving.getSourcePhotoDraftId(), job.getPhotoFileId()).stream()
                .map(FieldRecord::getId)
                .filter(id -> !id.equals(leaving.getId()))
                .toList();
        if (candidates.isEmpty()) {
            return false;
        }
        // 사진을 바꿨다 되돌린 기록처럼 이미 자기 작업이 있는 기록에는 넘기지 않는다(기록·단계 유일 제약).
        Set<Long> owners = photoJobRepository.findByFieldRecordIdInAndStage(candidates, FIRST_STAGE).stream()
                .map(PhotoJob::getFieldRecordId)
                .collect(Collectors.toSet());
        Optional<Long> heir = candidates.stream().filter(id -> !owners.contains(id)).findFirst();
        if (heir.isEmpty()) {
            return false;
        }
        job.reassignRecord(heir.get(), now);
        // 바로 이어서 이 기록의 새 작업을 넣을 수 있게 넘긴 것을 먼저 반영한다(기록·단계 유일 제약).
        photoJobRepository.flush();
        return true;
    }

    @Transactional
    public void onPhotoReplaced(FieldRecord record) {
        if (!isPhoto(record)) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        PhotoJob job = photoJobRepository
                .findByFieldRecordIdAndStageForUpdate(record.getId(), FIRST_STAGE)
                .orElse(null);
        if (job == null) {
            if (properties.enabled()) {
                createJob(record, now);
            }
            return;
        }
        if (job.getPhotoFileId().equals(record.getPhotoFileId())) {
            return;
        }
        // BE-076: 예전 사진을 아직 쓰는 다른 기록이 있으면 작업은 그 기록에 남기고, 이 기록은 새로 점검한다.
        if (handOverToSibling(job, record, now)) {
            // 큐가 꺼져 있어도 새 사진 작업을 만들어 둔다(아래 다시 대기시키는 경우와 같이, 다시 켜면 처리된다).
            createJob(record, now);
            return;
        }
        // 큐가 꺼져 있어도 새 사진 기준으로 다시 대기시켜, 다시 켜면 그대로 처리된다.
        job.restartForNewPhoto(record.getPhotoFileId(), now);
        enqueueCurrentAttempt(job, now);
    }

    @Transactional
    public void onRecordDeleted(Long recordId) {
        PhotoJob job = photoJobRepository
                .findByFieldRecordIdAndStageForUpdate(recordId, FIRST_STAGE)
                .orElse(null);
        if (job == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        // BE-076: 같은 사진을 쓰는 다른 기록이 남아 있으면 취소하지 않고 그 기록에 넘긴다.
        FieldRecord deleted = fieldRecordRepository.findById(recordId).orElse(null);
        if (deleted != null && handOverToSibling(job, deleted, now)) {
            return;
        }
        if (job.isCancelable()) {
            job.cancel(now);
        }
    }

    private void createJob(FieldRecord record, OffsetDateTime now) {
        FieldSession session = fieldSessionRepository
                .findById(record.getSessionId())
                .orElseThrow(() -> new IllegalStateException(
                        "현장 기록의 세션이 없습니다. recordId=" + record.getId()
                ));
        PhotoJob job = photoJobRepository.save(PhotoJob.create(
                idGenerator.generate(),
                record.getId(),
                record.getAuthorId(),
                session.getStudyId(),
                record.getPhotoFileId(),
                FIRST_STAGE,
                now
        ));
        enqueueCurrentAttempt(job, now);
    }

    /** 작업의 현재 attempt를 발행 대기열에 넣는다. 호출자 트랜잭션에서 실행된다. */
    public void enqueueCurrentAttempt(PhotoJob job, OffsetDateTime now) {
        FileMeta photo = fileMetaRepository.findById(job.getPhotoFileId())
                .orElseThrow(() -> new IllegalStateException(
                        "사진 파일이 없습니다. fileId=" + job.getPhotoFileId()
                ));
        outboxRepository.save(PhotoJobOutbox.pending(
                job.getId(),
                new PhotoJobDispatchCommand(
                        job.getJobId(),
                        job.getAttemptNo(),
                        job.getStage(),
                        photo.getId(),
                        photo.getS3Key(),
                        contentTypeOf(photo)
                ),
                now
        ));
    }

    /**
     * 형식 정보가 없어도 기록 저장은 막지 않는다. AI 워커가 지원하지 않는 형식으로
     * 판정해 작업이 실패로 보인다.
     */
    private static String contentTypeOf(FileMeta photo) {
        String contentType = photo.getContentType();
        return contentType == null || contentType.isBlank()
                ? UNKNOWN_CONTENT_TYPE
                : contentType;
    }

    private static boolean isPhoto(FieldRecord record) {
        return record != null
                && record.getSourceType() == FieldRecordSourceType.PHOTO
                && record.getPhotoFileId() != null
                && !record.isDeleted();
    }
}
