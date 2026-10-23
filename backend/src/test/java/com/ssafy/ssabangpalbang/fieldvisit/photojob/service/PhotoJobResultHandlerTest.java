package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PhotoJobResultHandlerTest {

    private static final OffsetDateTime T0 =
            OffsetDateTime.of(2026, 10, 22, 20, 0, 0, 0, ZoneOffset.ofHours(9));

    private PhotoJobRepository repository;
    private PhotoJobResultHandler handler;
    private PhotoJob job;

    @BeforeEach
    void setUp() {
        repository = mock(PhotoJobRepository.class);
        handler = new PhotoJobResultHandler(
                repository,
                Clock.fixed(T0.plusSeconds(10).toInstant(), ZoneOffset.UTC)
        );
        job = PhotoJob.create("pjob-1", 900L, 42L, 7L, 300L, PhotoJobStage.QUALITY_CHECK, T0);
        when(repository.findByJobIdForUpdate("pjob-1")).thenReturn(Optional.of(job));
    }

    @Test
    void 처리_시작을_반영하고_중복은_무시한다() {
        assertThat(handler.markProcessing("pjob-1", 1, PhotoJobStage.QUALITY_CHECK, T0.plusSeconds(1)))
                .isEqualTo(PhotoJobResultHandler.Outcome.APPLIED);
        assertThat(handler.markProcessing("pjob-1", 1, PhotoJobStage.QUALITY_CHECK, T0.plusSeconds(1)))
                .isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_DUPLICATE);
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PROCESSING);
    }

    @Test
    void 처리_시작_없이_완료가_먼저_와도_반영한다() {
        PhotoJobResultHandler.Outcome outcome = complete(1, PhotoQualityVerdict.OK, List.of());

        assertThat(outcome).isEqualTo(PhotoJobResultHandler.Outcome.APPLIED);
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.COMPLETED);
    }

    @Test
    void 이전_attempt와_미래_attempt_결과는_무시한다() {
        job.fail("X", "y", true, T0.plusSeconds(1));
        job.prepareRetry(T0.plusSeconds(2));

        assertThat(complete(1, PhotoQualityVerdict.OK, List.of()))
                .isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_STALE);
        assertThat(complete(3, PhotoQualityVerdict.OK, List.of()))
                .isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_FUTURE);
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);
    }

    @Test
    void 취소된_작업에는_결과를_반영하지_않는다() {
        job.cancel(T0.plusSeconds(1));

        assertThat(handler.handleFailure(
                "pjob-1", 1, PhotoJobStage.QUALITY_CHECK, "X", "late", true, T0.plusSeconds(2)
        )).isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_DUPLICATE);
        assertThat(complete(1, PhotoQualityVerdict.OK, List.of()))
                .isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_DUPLICATE);
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.CANCELED);
    }

    @Test
    void 모르는_작업_결과는_무시한다() {
        when(repository.findByJobIdForUpdate("pjob-unknown")).thenReturn(Optional.empty());

        assertThat(handler.markProcessing("pjob-unknown", 1, PhotoJobStage.QUALITY_CHECK, T0))
                .isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_UNKNOWN);
    }

    @Test
    void 실패를_반영한다() {
        handler.handleFailure(
                "pjob-1", 1, PhotoJobStage.QUALITY_CHECK,
                "INVALID_IMAGE", "decode failed", false, T0.plusSeconds(1)
        );

        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.FAILED);
        assertThat(job.getFailCode()).isEqualTo("INVALID_IMAGE");
        assertThat(job.isRetryable()).isFalse();
    }

    private PhotoJobResultHandler.Outcome complete(
            int attemptNo,
            PhotoQualityVerdict verdict,
            List<String> issues
    ) {
        return handler.handleQualityCompleted(
                "pjob-1",
                attemptNo,
                verdict,
                issues,
                PhotoCaptionPolicy.NORMAL,
                "photo-quality-v1",
                T0.plusSeconds(3)
        );
    }
}
