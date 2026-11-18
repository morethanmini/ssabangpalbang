package com.ssafy.ssabangpalbang.fieldvisit.photojob.domain;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoJobTest {

    private static final OffsetDateTime T0 =
            OffsetDateTime.of(2026, 10, 22, 20, 0, 0, 0, ZoneOffset.ofHours(9));

    @Test
    void 새_작업은_첫_attempt의_대기_상태다() {
        PhotoJob job = newJob();

        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);
        assertThat(job.getAttemptNo()).isEqualTo(1);
        assertThat(job.acceptsWorkerResult()).isTrue();
        assertThat(job.isCancelable()).isTrue();
    }

    @Test
    void 품질_통과면_완료되고_재촬영_권장이면_검토_필요가_된다() {
        PhotoJob ok = newJob();
        ok.completeQualityCheck(
                PhotoQualityVerdict.OK, List.of(), PhotoCaptionPolicy.NORMAL,
                "photo-quality-v1", T0.plusSeconds(1), T0.plusSeconds(1)
        );
        PhotoJob retake = newJob();
        retake.completeQualityCheck(
                PhotoQualityVerdict.RETAKE_RECOMMENDED,
                List.of("BLURRY", "TOO_DARK"),
                PhotoCaptionPolicy.UNCERTAIN_ONLY,
                "photo-quality-v1",
                T0.plusSeconds(1),
                T0.plusSeconds(1)
        );

        assertThat(ok.getStatus()).isEqualTo(PhotoJobStatus.COMPLETED);
        assertThat(ok.qualityIssueList()).isEmpty();
        assertThat(retake.getStatus()).isEqualTo(PhotoJobStatus.REVIEW_REQUIRED);
        assertThat(retake.qualityIssueList()).containsExactly("BLURRY", "TOO_DARK");
        assertThat(retake.acceptsWorkerResult()).isFalse();
        assertThat(retake.isCancelable()).isTrue();
    }

    @Test
    void 검토_필요_작업은_그대로_사용하면_완료_재촬영하면_취소된다() {
        PhotoJob useAsIs = reviewRequiredJob();
        useAsIs.decide(PhotoQualityDecision.USE_AS_IS, T0.plusSeconds(5));
        PhotoJob retake = reviewRequiredJob();
        retake.decide(PhotoQualityDecision.RETAKE, T0.plusSeconds(5));

        assertThat(useAsIs.getStatus()).isEqualTo(PhotoJobStatus.COMPLETED);
        assertThat(useAsIs.getCaptionPolicy()).isEqualTo(PhotoCaptionPolicy.UNCERTAIN_ONLY);
        assertThat(retake.getStatus()).isEqualTo(PhotoJobStatus.CANCELED);
        assertThat(retake.getUserDecision()).isEqualTo(PhotoQualityDecision.RETAKE);
        assertThat(retake.getDecidedAt()).isEqualTo(T0.plusSeconds(5));
    }

    @Test
    void 검토가_필요하지_않으면_선택을_저장할_수_없다() {
        PhotoJob job = newJob();

        assertThatThrownBy(() -> job.decide(PhotoQualityDecision.USE_AS_IS, T0))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 재시도는_재시도_가능한_실패에서만_되고_결과를_비운다() {
        PhotoJob job = newJob();
        job.fail("PHOTO_DOWNLOAD_FAILED", "timeout", true, T0.plusSeconds(1));

        job.prepareRetry(T0.plusSeconds(2));

        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);
        assertThat(job.getAttemptNo()).isEqualTo(2);
        assertThat(job.getRetryCount()).isEqualTo(1);
        assertThat(job.getFailCode()).isNull();
        assertThat(job.isRetryable()).isFalse();

        PhotoJob permanent = newJob();
        permanent.fail("INVALID_IMAGE", "decode", false, T0.plusSeconds(1));
        assertThatThrownBy(() -> permanent.prepareRetry(T0.plusSeconds(2)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 사진을_교체하면_재시도_횟수도_다시_센다() {
        PhotoJob job = newJob();
        job.fail("PHOTO_DOWNLOAD_FAILED", "timeout", true, T0.plusSeconds(1));
        job.prepareRetry(T0.plusSeconds(2));

        job.restartForNewPhoto(301L, T0.plusSeconds(3));

        assertThat(job.getRetryCount()).isZero();
        assertThat(job.getAttemptNo()).isEqualTo(3);
    }

    @Test
    void 사진을_교체하면_어떤_상태든_새_attempt로_다시_시작한다() {
        PhotoJob job = reviewRequiredJob();
        job.decide(PhotoQualityDecision.USE_AS_IS, T0.plusSeconds(3));

        job.restartForNewPhoto(301L, T0.plusSeconds(4));

        assertThat(job.getPhotoFileId()).isEqualTo(301L);
        assertThat(job.getAttemptNo()).isEqualTo(2);
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);
        assertThat(job.getQualityVerdict()).isNull();
        assertThat(job.getUserDecision()).isNull();
        assertThat(job.getRetryCount()).isZero();
    }

    @Test
    void 끝난_작업에는_워커_결과를_반영하거나_취소할_수_없다() {
        PhotoJob job = newJob();
        job.cancel(T0.plusSeconds(1));

        assertThatThrownBy(() -> job.fail("X", "late", true, T0.plusSeconds(2)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> job.cancel(T0.plusSeconds(2)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 실패_사유는_컬럼_길이에_맞게_자른다() {
        PhotoJob job = newJob();

        job.fail("C".repeat(150), "R".repeat(700), true, T0.plusSeconds(1));

        assertThat(job.getFailCode()).hasSize(PhotoJob.MAX_FAIL_CODE_LENGTH);
        assertThat(job.getFailReason()).hasSize(PhotoJob.MAX_FAIL_REASON_LENGTH);
    }

    private static PhotoJob reviewRequiredJob() {
        PhotoJob job = newJob();
        job.completeQualityCheck(
                PhotoQualityVerdict.RETAKE_RECOMMENDED,
                List.of("BLURRY"),
                PhotoCaptionPolicy.UNCERTAIN_ONLY,
                "photo-quality-v1",
                T0.plusSeconds(1),
                T0.plusSeconds(1)
        );
        return job;
    }

    private static PhotoJob newJob() {
        return PhotoJob.create(
                "pjob-test", 900L, 42L, 7L, 300L, PhotoJobStage.QUALITY_CHECK, T0
        );
    }
}
