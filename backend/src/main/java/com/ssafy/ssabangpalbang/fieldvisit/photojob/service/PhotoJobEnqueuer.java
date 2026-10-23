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
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldSessionRepository;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;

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
        if (photoJobRepository
                .findByFieldRecordIdAndStage(record.getId(), FIRST_STAGE)
                .isPresent()) {
            return;
        }
        createJob(record, OffsetDateTime.now(clock));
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
        // 큐가 꺼져 있어도 새 사진 기준으로 다시 대기시켜, 다시 켜면 그대로 처리된다.
        job.restartForNewPhoto(record.getPhotoFileId(), now);
        enqueueCurrentAttempt(job, now);
    }

    @Transactional
    public void onRecordDeleted(Long recordId) {
        photoJobRepository
                .findByFieldRecordIdAndStageForUpdate(recordId, FIRST_STAGE)
                .filter(PhotoJob::isCancelable)
                .ifPresent(job -> job.cancel(OffsetDateTime.now(clock)));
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
