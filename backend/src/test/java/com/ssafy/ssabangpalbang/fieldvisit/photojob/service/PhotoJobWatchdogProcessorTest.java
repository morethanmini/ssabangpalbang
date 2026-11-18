package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photodraft.PhotoDraftAnalysisService;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PhotoJobWatchdogProcessorTest {

    private static final OffsetDateTime T0 =
            OffsetDateTime.of(2026, 10, 22, 11, 0, 0, 0, ZoneOffset.UTC);

    private PhotoJobRepository repository;
    private PhotoJobWatchdogProcessor processor;
    private PhotoJob job;

    @BeforeEach
    void setUp() {
        repository = mock(PhotoJobRepository.class);
        processor = new PhotoJobWatchdogProcessor(
                repository,
                PhotoJobPropertiesFixture.enabled(10),
                mock(PhotoDraftAnalysisService.class)
        );
        job = PhotoJob.create("pjob-1", 900L, 42L, 7L, 300L, PhotoJobStage.QUALITY_CHECK, T0);
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(job));
    }

    @Test
    void 발행_후_오래_시작되지_않은_작업을_재시도_가능한_실패로_만든다() {
        job.recordDispatched(T0);

        processor.failOne(1L, PhotoJobStatus.PENDING, "PHOTO_WORKER_UNAVAILABLE", "late", T0.plusMinutes(6));

        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.FAILED);
        assertThat(job.isRetryable()).isTrue();
    }

    @Test
    void 처리_중_시간이_초과된_작업을_실패로_만든다() {
        job.start(T0, T0);

        processor.failOne(1L, PhotoJobStatus.PROCESSING, "PHOTO_PROCESSING_TIMEOUT", "slow", T0.plusMinutes(6));

        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.FAILED);
        assertThat(job.getFailCode()).isEqualTo("PHOTO_PROCESSING_TIMEOUT");
    }

    @Test
    void 잠근_뒤_이미_상태가_바뀌었거나_아직_기한_전이면_건드리지_않는다() {
        job.recordDispatched(T0);
        processor.failOne(1L, PhotoJobStatus.PENDING, "X", "early", T0.plusMinutes(1));
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);

        job.start(T0.plusMinutes(2), T0.plusMinutes(2));
        processor.failOne(1L, PhotoJobStatus.PENDING, "X", "moved", T0.plusMinutes(10));
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PROCESSING);
    }
}
