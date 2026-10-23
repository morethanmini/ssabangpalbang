package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityDecision;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.dto.response.PhotoJobStatusResponse;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.response.PhotoJobResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitReadStatus;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * 현장 사진 기록의 처리 작업 조회와 사용자 조작(재시도·취소·재촬영 선택)이다.
 *
 * <p>조회는 원본 현장 기록을 볼 수 있는 사람, 조작은 기록 작성자만 할 수 있다.</p>
 */
@Service
@RequiredArgsConstructor
public class PhotoJobService {

    private final FieldVisitAccessService fieldVisitAccessService;
    private final FieldRecordRepository fieldRecordRepository;
    private final PhotoJobRepository photoJobRepository;
    private final PhotoJobEnqueuer enqueuer;
    private final PhotoJobProperties properties;
    private final Clock clock;

    @Transactional(readOnly = true)
    public PhotoJobStatusResponse get(Long studyId, Long memberId, Long recordId) {
        FieldVisitReadStatus readStatus = fieldVisitAccessService.readRecordStatus(
                studyId,
                memberId,
                ErrorCode.FIELD_RECORD_ACCESS_DENIED
        );
        if (!readStatus.isSessionStarted()) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_NOT_FOUND);
        }
        FieldRecord record = fieldRecordRepository
                .findByIdAndSessionId(recordId, readStatus.sessionId())
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_RECORD_NOT_FOUND));
        PhotoJob job = photoJobRepository
                .findByFieldRecordIdAndStage(record.getId(), PhotoJobEnqueuer.FIRST_STAGE)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_PHOTO_JOB_NOT_FOUND));
        return toResponse(job);
    }

    @Transactional
    public Result retry(Long studyId, Long memberId, Long recordId) {
        PhotoJob job = lockAuthorJob(studyId, memberId, recordId);
        if (job.getStatus() == PhotoJobStatus.PENDING
                || job.getStatus() == PhotoJobStatus.PROCESSING) {
            return new Result(
                    PhotoJobResponseCode.FIELD_PHOTO_JOB_ALREADY_IN_PROGRESS,
                    toResponse(job)
            );
        }
        if (job.getStatus() != PhotoJobStatus.FAILED || !job.isRetryable()) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_JOB_RETRY_NOT_ALLOWED);
        }
        if (job.getRetryCount() >= properties.maxUserRetries()) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_JOB_RETRY_LIMIT_EXCEEDED);
        }
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_JOB_UNAVAILABLE);
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        job.prepareRetry(now);
        enqueuer.enqueueCurrentAttempt(job, now);
        return new Result(PhotoJobResponseCode.FIELD_PHOTO_JOB_RETRY_ACCEPTED, toResponse(job));
    }

    @Transactional
    public Result cancel(Long studyId, Long memberId, Long recordId) {
        PhotoJob job = lockAuthorJob(studyId, memberId, recordId);
        if (job.getStatus() == PhotoJobStatus.CANCELED) {
            return new Result(
                    PhotoJobResponseCode.FIELD_PHOTO_JOB_ALREADY_CANCELED,
                    toResponse(job)
            );
        }
        if (!job.isCancelable()) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_JOB_CANCEL_NOT_ALLOWED);
        }
        job.cancel(OffsetDateTime.now(clock));
        return new Result(PhotoJobResponseCode.FIELD_PHOTO_JOB_CANCELED, toResponse(job));
    }

    @Transactional
    public Result decide(
            Long studyId,
            Long memberId,
            Long recordId,
            PhotoQualityDecision decision
    ) {
        PhotoJob job = lockAuthorJob(studyId, memberId, recordId);
        if (job.getUserDecision() == decision) {
            return new Result(
                    PhotoJobResponseCode.FIELD_PHOTO_JOB_DECISION_ALREADY_SAVED,
                    toResponse(job)
            );
        }
        if (job.getStatus() != PhotoJobStatus.REVIEW_REQUIRED) {
            throw new BusinessException(ErrorCode.FIELD_PHOTO_JOB_DECISION_NOT_ALLOWED);
        }
        job.decide(decision, OffsetDateTime.now(clock));
        return new Result(PhotoJobResponseCode.FIELD_PHOTO_JOB_DECISION_SAVED, toResponse(job));
    }

    private PhotoJob lockAuthorJob(Long studyId, Long memberId, Long recordId) {
        FieldVisitParticipation participation =
                fieldVisitAccessService.requireWritableParticipation(
                        studyId,
                        memberId,
                        ErrorCode.FIELD_RECORD_UPDATE_FORBIDDEN,
                        FieldVisitAccessService.FIELD_RECORD_PARTICIPANT_ENDED_MESSAGE
                );
        FieldRecord record = fieldRecordRepository
                .findByIdAndSessionIdForUpdate(recordId, participation.session().getId())
                .filter(found -> !found.isDeleted())
                .filter(found -> found.getSourceType() == FieldRecordSourceType.PHOTO)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_RECORD_NOT_FOUND));
        if (!memberId.equals(record.getAuthorId())) {
            throw new BusinessException(ErrorCode.FIELD_RECORD_UPDATE_FORBIDDEN);
        }
        return photoJobRepository
                .findByFieldRecordIdAndStageForUpdate(
                        record.getId(),
                        PhotoJobEnqueuer.FIRST_STAGE
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.FIELD_PHOTO_JOB_NOT_FOUND));
    }

    private PhotoJobStatusResponse toResponse(PhotoJob job) {
        return PhotoJobStatusResponse.from(job, properties.maxUserRetries());
    }

    public record Result(PhotoJobResponseCode responseCode, PhotoJobStatusResponse response) {
    }
}
