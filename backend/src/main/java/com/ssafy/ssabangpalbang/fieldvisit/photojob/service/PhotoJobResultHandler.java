package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 워커 결과를 작업에 반영한다. 같은 결과의 중복 수신, 이전 attempt의 늦은 결과,
 * 취소·완료된 작업에 대한 결과는 상태를 바꾸지 않고 무시한다.
 */
@Service
@RequiredArgsConstructor
public class PhotoJobResultHandler {

    private static final Logger log =
            LoggerFactory.getLogger(PhotoJobResultHandler.class);

    private final PhotoJobRepository photoJobRepository;
    private final Clock clock;

    @Transactional
    public Outcome markProcessing(
            String jobId,
            int attemptNo,
            PhotoJobStage stage,
            OffsetDateTime startedAt
    ) {
        Current current = current(jobId, attemptNo, stage);
        if (current.outcome() != null) {
            return current.outcome();
        }
        PhotoJob job = current.job();
        if (job.getStatus() != PhotoJobStatus.PENDING) {
            return Outcome.IGNORED_DUPLICATE;
        }
        job.start(startedAt, OffsetDateTime.now(clock));
        return Outcome.APPLIED;
    }

    @Transactional
    public Outcome handleQualityCompleted(
            String jobId,
            int attemptNo,
            PhotoQualityVerdict verdict,
            List<String> issues,
            PhotoCaptionPolicy captionPolicy,
            String criteriaVersion,
            OffsetDateTime completedAt
    ) {
        Current current = current(jobId, attemptNo, PhotoJobStage.QUALITY_CHECK);
        if (current.outcome() != null) {
            return current.outcome();
        }
        PhotoJob job = current.job();
        if (!job.acceptsWorkerResult()) {
            return Outcome.IGNORED_DUPLICATE;
        }
        job.completeQualityCheck(
                verdict,
                issues,
                captionPolicy,
                criteriaVersion,
                completedAt,
                OffsetDateTime.now(clock)
        );
        return Outcome.APPLIED;
    }

    @Transactional
    public Outcome handleFailure(
            String jobId,
            int attemptNo,
            PhotoJobStage stage,
            String failCode,
            String failReason,
            boolean retryable,
            OffsetDateTime failedAt
    ) {
        Current current = current(jobId, attemptNo, stage);
        if (current.outcome() != null) {
            return current.outcome();
        }
        PhotoJob job = current.job();
        if (!job.acceptsWorkerResult()) {
            return Outcome.IGNORED_DUPLICATE;
        }
        job.fail(failCode, failReason, retryable, failedAt);
        return Outcome.APPLIED;
    }

    private Current current(String jobId, int attemptNo, PhotoJobStage stage) {
        PhotoJob job = photoJobRepository.findByJobIdForUpdate(jobId).orElse(null);
        if (job == null) {
            return Current.ignored(Outcome.IGNORED_UNKNOWN);
        }
        if (job.getStage() != stage) {
            throw new IllegalArgumentException(
                    "사진 작업 단계가 일치하지 않습니다. jobId=" + jobId
            );
        }
        if (attemptNo < job.getAttemptNo()) {
            return Current.ignored(Outcome.IGNORED_STALE);
        }
        if (attemptNo > job.getAttemptNo()) {
            log.warn(
                    "현재보다 큰 사진 작업 attempt 결과를 무시합니다. "
                            + "jobId={}, resultAttemptNo={}, currentAttemptNo={}",
                    jobId,
                    attemptNo,
                    job.getAttemptNo()
            );
            return Current.ignored(Outcome.IGNORED_FUTURE);
        }
        return new Current(job, null);
    }

    public enum Outcome {
        APPLIED,
        IGNORED_STALE,
        IGNORED_FUTURE,
        IGNORED_DUPLICATE,
        IGNORED_UNKNOWN
    }

    private record Current(PhotoJob job, Outcome outcome) {

        private static Current ignored(Outcome outcome) {
            return new Current(null, outcome);
        }
    }
}
