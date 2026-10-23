package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutboxStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobOutboxRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * 발행 대기열을 주기적으로 보내고, 워커가 받지 않거나 오래 걸리는 작업을
 * 재시도 가능한 실패로 정리한다. 한 건의 오류가 다른 건을 막지 않는다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.photo-job",
        name = "enabled",
        havingValue = "true"
)
public class PhotoJobScheduler {

    static final String PENDING_TIMEOUT_CODE = "PHOTO_WORKER_UNAVAILABLE";
    static final String PROCESSING_TIMEOUT_CODE = "PHOTO_PROCESSING_TIMEOUT";

    private static final Logger log =
            LoggerFactory.getLogger(PhotoJobScheduler.class);

    private final PhotoJobOutboxRepository outboxRepository;
    private final PhotoJobRepository photoJobRepository;
    private final PhotoJobOutboxProcessor outboxProcessor;
    private final PhotoJobWatchdogProcessor watchdogProcessor;
    private final PhotoJobProperties properties;
    private final Clock clock;

    @Scheduled(
            fixedDelayString =
                    "${ssabangpalbang.fieldvisit.photo-job.outbox-poll-interval:1s}"
    )
    public void publishReadyRequests() {
        outboxRepository.findReadyIds(
                        PhotoJobOutboxStatus.PENDING,
                        OffsetDateTime.now(clock),
                        PageRequest.of(0, properties.batchSize())
                )
                .forEach(id -> safely("outbox", id, () -> outboxProcessor.process(id)));
    }

    @Scheduled(
            fixedDelayString =
                    "${ssabangpalbang.fieldvisit.photo-job.watchdog-interval:30s}"
    )
    public void failStaleJobs() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        PageRequest page = PageRequest.of(0, properties.batchSize());
        photoJobRepository.findStalePendingIds(
                        now.minus(properties.pendingTimeout()),
                        page
                )
                .forEach(id -> safely("watchdog", id, () -> watchdogProcessor.failOne(
                        id,
                        PhotoJobStatus.PENDING,
                        PENDING_TIMEOUT_CODE,
                        "Photo worker did not start the dispatched request in time",
                        now
                )));
        photoJobRepository.findStaleProcessingIds(
                        now.minus(properties.processingTimeout()),
                        page
                )
                .forEach(id -> safely("watchdog", id, () -> watchdogProcessor.failOne(
                        id,
                        PhotoJobStatus.PROCESSING,
                        PROCESSING_TIMEOUT_CODE,
                        "Photo processing exceeded the configured timeout",
                        now
                )));
    }

    private void safely(String task, Long id, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            log.error("Photo job {} failed. id={}", task, id, failure);
        }
    }
}
