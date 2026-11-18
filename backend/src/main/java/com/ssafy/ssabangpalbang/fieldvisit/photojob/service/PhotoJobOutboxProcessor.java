package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutbox;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.PhotoJobDispatchPort;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobOutboxRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photodraft.PhotoDraftAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * 발행 대기열 1건을 Kafka로 보낸다. 작업이 더는 해당 attempt를 기다리지 않으면
 * 발행하지 않고 폐기한다.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.photo-job",
        name = "enabled",
        havingValue = "true"
)
public class PhotoJobOutboxProcessor {

    static final String FAILURE_CODE = "KAFKA_DISPATCH_FAILED";
    private static final String FAILURE_REASON =
            "Photo job request could not be delivered after retries";

    private final PhotoJobOutboxRepository outboxRepository;
    private final PhotoJobRepository photoJobRepository;
    private final PhotoJobDispatchPort dispatchPort;
    private final PhotoJobProperties properties;
    private final PhotoDraftAnalysisService draftAnalysisService;
    private final Clock clock;

    @Transactional
    public void process(Long outboxId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        PhotoJobOutbox outbox = outboxRepository.findByIdForUpdate(outboxId)
                .orElse(null);
        if (outbox == null || !outbox.isReady(now)) {
            return;
        }
        PhotoJob job = photoJobRepository
                .findByIdForUpdate(outbox.getPhotoJobId())
                .orElse(null);
        if (job == null
                || job.getStatus() != PhotoJobStatus.PENDING
                || job.getAttemptNo() != outbox.getAttemptNo()) {
            outbox.markObsolete(now);
            return;
        }

        try {
            dispatchPort.dispatch(outbox.toCommand());
        } catch (RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) {
                throw failure;
            }
            boolean exhausted = outbox.recordFailure(
                    failure,
                    properties.dispatchMaxAttempts(),
                    properties.dispatchRetryDelay(outbox.getAttemptCount() + 1),
                    now
            );
            if (exhausted) {
                job.fail(FAILURE_CODE, FAILURE_REASON, true, now);
                if (job.isDraftJob()) {
                    draftAnalysisService.onJobFailed(job);
                }
            }
            return;
        }
        job.recordDispatched(now);
        outbox.markPublished(now);
    }
}
