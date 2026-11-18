package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photodraft.PhotoDraftAnalysisService;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka.PhotoJobResultMessage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhotoJobResultHandlerTest {

    private static final OffsetDateTime T0 =
            OffsetDateTime.of(2026, 10, 22, 20, 0, 0, 0, ZoneOffset.ofHours(9));

    private PhotoJobRepository repository;
    private PhotoDraftAnalysisService draftAnalysis;
    private PhotoJobResultHandler handler;
    private PhotoJob job;

    @BeforeEach
    void setUp() {
        repository = mock(PhotoJobRepository.class);
        draftAnalysis = mock(PhotoDraftAnalysisService.class);
        handler = new PhotoJobResultHandler(
                repository,
                draftAnalysis,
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

    @Test
    void 초안_관찰_결과는_작업을_끝내고_메타데이터를_남긴_뒤_초안에_넘긴다() {
        PhotoJob draftJob = PhotoJob.createForDraft("pjob-d", 31L, 42L, 7L, 300L, PhotoJobStage.OBSERVATION, T0);
        when(repository.findByJobIdForUpdate("pjob-d")).thenReturn(Optional.of(draftJob));
        var observation = new PhotoJobResultMessage.Observation(
                PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                List.of(new PhotoJobResultMessage.ObservationItem("obs-1", "바닥에 물이 고여 있음")),
                new PhotoJobResultMessage.Meta("qwen3-vl-8b", "obs-v1")
        );

        assertThat(handler.handleObservationCompleted("pjob-d", 1, observation, T0.plusSeconds(5)))
                .isEqualTo(PhotoJobResultHandler.Outcome.APPLIED);

        assertThat(draftJob.getStatus()).isEqualTo(PhotoJobStatus.COMPLETED);
        assertThat(draftJob.getModelVersion()).isEqualTo("qwen3-vl-8b");
        assertThat(draftJob.getPromptVersion()).isEqualTo("obs-v1");
        verify(draftAnalysis).onObservationCompleted(draftJob, observation);
        // 같은 결과가 다시 오면 초안에 두 번 넘기지 않는다.
        assertThat(handler.handleObservationCompleted("pjob-d", 1, observation, T0.plusSeconds(5)))
                .isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_DUPLICATE);
        verify(draftAnalysis).onObservationCompleted(any(), any());
    }

    @Test
    void 초안_작업_실패는_초안에_알리고_기록_작업_실패는_알리지_않는다() {
        PhotoJob draftJob = PhotoJob.createForDraft("pjob-d", 31L, 42L, 7L, 300L, PhotoJobStage.ITEM_SUGGESTION, T0);
        when(repository.findByJobIdForUpdate("pjob-d")).thenReturn(Optional.of(draftJob));

        handler.handleFailure("pjob-d", 1, PhotoJobStage.ITEM_SUGGESTION, "LLM_TIMEOUT", "timeout", true, T0);
        handler.handleFailure("pjob-1", 1, PhotoJobStage.QUALITY_CHECK, "INVALID_IMAGE", "bad", false, T0);

        verify(draftAnalysis).onJobFailed(draftJob);
        verify(draftAnalysis, never()).onJobFailed(job);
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
