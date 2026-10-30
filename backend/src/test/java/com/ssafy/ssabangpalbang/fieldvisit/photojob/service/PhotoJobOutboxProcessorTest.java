package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photodraft.PhotoDraftAnalysisService;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutbox;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutboxStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.PhotoJobDispatchPort;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobOutboxRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhotoJobOutboxProcessorTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 10, 22, 11, 0, 0, 0, ZoneOffset.UTC);

    private PhotoJobOutboxRepository outboxRepository;
    private PhotoJobRepository jobRepository;
    private PhotoJobDispatchPort dispatchPort;
    private PhotoJobOutboxProcessor processor;
    private PhotoJob job;
    private PhotoJobOutbox outbox;

    @BeforeEach
    void setUp() {
        outboxRepository = mock(PhotoJobOutboxRepository.class);
        jobRepository = mock(PhotoJobRepository.class);
        dispatchPort = mock(PhotoJobDispatchPort.class);
        processor = new PhotoJobOutboxProcessor(
                outboxRepository,
                jobRepository,
                dispatchPort,
                PhotoJobPropertiesFixture.enabled(2),
                mock(PhotoDraftAnalysisService.class),
                Clock.fixed(NOW.toInstant(), ZoneOffset.UTC)
        );
        job = PhotoJob.create("pjob-1", 900L, 42L, 7L, 300L, PhotoJobStage.QUALITY_CHECK, NOW);
        ReflectionTestUtils.setField(job, "id", 10L);
        outbox = PhotoJobOutbox.pending(
                10L,
                new PhotoJobDispatchCommand(
                        "pjob-1", 1, PhotoJobStage.QUALITY_CHECK, 300L, "photo/a.jpg", "image/jpeg"
                ),
                NOW
        );
        when(outboxRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(outbox));
        when(jobRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(job));
    }

    @Test
    void 대기_작업의_현재_attempt를_발행한다() {
        processor.process(1L);

        verify(dispatchPort).dispatch(outbox.toCommand());
        assertThat(outbox.getStatus()).isEqualTo(PhotoJobOutboxStatus.PUBLISHED);
        assertThat(job.getDispatchCount()).isEqualTo(1);
        assertThat(job.getLastDispatchedAt()).isEqualTo(NOW);
    }

    @Test
    void 취소된_작업이나_지난_attempt는_발행하지_않고_폐기한다() {
        job.cancel(NOW);

        processor.process(1L);

        verify(dispatchPort, never()).dispatch(any());
        assertThat(outbox.getStatus()).isEqualTo(PhotoJobOutboxStatus.FAILED);
    }

    @Test
    void 발행_실패를_최대_횟수까지_넘기면_작업을_재시도_가능한_실패로_만든다() {
        doThrow(new IllegalStateException("broker down")).when(dispatchPort).dispatch(any());

        processor.process(1L);
        assertThat(outbox.getStatus()).isEqualTo(PhotoJobOutboxStatus.PENDING);
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);

        ReflectionTestUtils.setField(outbox, "nextAttemptAt", NOW);
        processor.process(1L);

        assertThat(outbox.getStatus()).isEqualTo(PhotoJobOutboxStatus.FAILED);
        assertThat(outbox.getLastError()).isEqualTo("broker down");
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.FAILED);
        assertThat(job.getFailCode()).isEqualTo(PhotoJobOutboxProcessor.FAILURE_CODE);
        assertThat(job.isRetryable()).isTrue();
    }
}
