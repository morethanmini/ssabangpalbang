package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldParticipant;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityDecision;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.response.PhotoJobResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhotoJobServiceTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 10, 22, 11, 0, 0, 0, ZoneOffset.UTC);
    private static final Long STUDY_ID = 7L;
    private static final Long AUTHOR_ID = 42L;
    private static final Long RECORD_ID = 900L;

    private FieldVisitAccessService accessService;
    private FieldRecordRepository recordRepository;
    private PhotoJobRepository jobRepository;
    private PhotoJobEnqueuer enqueuer;
    private PhotoJob job;

    @BeforeEach
    void setUp() {
        accessService = mock(FieldVisitAccessService.class);
        recordRepository = mock(FieldRecordRepository.class);
        jobRepository = mock(PhotoJobRepository.class);
        enqueuer = mock(PhotoJobEnqueuer.class);

        FieldSession session = mock(FieldSession.class);
        when(session.getId()).thenReturn(100L);
        when(accessService.requireWritableParticipation(any(), any(), any(), any()))
                .thenReturn(new FieldVisitParticipation(session, mock(FieldParticipant.class)));
        FieldRecord record = FieldRecord.createPhoto(
                100L, 501L, AUTHOR_ID, 300L, "client-photo", "fp", Instant.now()
        );
        ReflectionTestUtils.setField(record, "id", RECORD_ID);
        when(recordRepository.findByIdAndSessionIdForUpdate(RECORD_ID, 100L))
                .thenReturn(Optional.of(record));
        job = PhotoJob.create("pjob-1", RECORD_ID, AUTHOR_ID, STUDY_ID, 300L, PhotoJobStage.QUALITY_CHECK, NOW);
        when(jobRepository.findByFieldRecordIdAndStageForUpdate(RECORD_ID, PhotoJobStage.QUALITY_CHECK))
                .thenReturn(Optional.of(job));
    }

    @Test
    void 작성자가_아니면_조작할_수_없다() {
        assertThatThrownBy(() -> service(true).cancel(STUDY_ID, 99L, RECORD_ID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FIELD_RECORD_UPDATE_FORBIDDEN);
        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);
    }

    @Test
    void 재시도_가능한_실패는_새_attempt로_다시_발행한다() {
        job.fail("PHOTO_DOWNLOAD_FAILED", "timeout", true, NOW);

        PhotoJobService.Result result = service(true).retry(STUDY_ID, AUTHOR_ID, RECORD_ID);

        assertThat(result.responseCode()).isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_RETRY_ACCEPTED);
        assertThat(result.response().attemptNo()).isEqualTo(2);
        verify(enqueuer).enqueueCurrentAttempt(eq(job), any());
    }

    @Test
    void 진행_중이면_재시도는_현재_상태를_돌려준다() {
        PhotoJobService.Result result = service(true).retry(STUDY_ID, AUTHOR_ID, RECORD_ID);

        assertThat(result.responseCode())
                .isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_ALREADY_IN_PROGRESS);
        verify(enqueuer, never()).enqueueCurrentAttempt(any(), any());
    }

    @Test
    void 재시도_불가_실패나_횟수_초과나_꺼진_큐에서는_재시도할_수_없다() {
        PhotoJob permanent = job;
        permanent.fail("INVALID_IMAGE", "decode", false, NOW);
        assertThatThrownBy(() -> service(true).retry(STUDY_ID, AUTHOR_ID, RECORD_ID))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FIELD_PHOTO_JOB_RETRY_NOT_ALLOWED);

        ReflectionTestUtils.setField(job, "retryable", true);
        ReflectionTestUtils.setField(job, "retryCount", 3);
        assertThatThrownBy(() -> service(true).retry(STUDY_ID, AUTHOR_ID, RECORD_ID))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FIELD_PHOTO_JOB_RETRY_LIMIT_EXCEEDED);

        ReflectionTestUtils.setField(job, "retryCount", 0);
        assertThatThrownBy(() -> service(false).retry(STUDY_ID, AUTHOR_ID, RECORD_ID))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FIELD_PHOTO_JOB_UNAVAILABLE);
    }

    @Test
    void 취소는_멱등이고_끝난_작업은_취소할_수_없다() {
        PhotoJobService service = service(true);

        assertThat(service.cancel(STUDY_ID, AUTHOR_ID, RECORD_ID).responseCode())
                .isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_CANCELED);
        assertThat(service.cancel(STUDY_ID, AUTHOR_ID, RECORD_ID).responseCode())
                .isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_ALREADY_CANCELED);

        PhotoJob done = PhotoJob.create("pjob-2", RECORD_ID, AUTHOR_ID, STUDY_ID, 300L, PhotoJobStage.QUALITY_CHECK, NOW);
        done.completeQualityCheck(
                PhotoQualityVerdict.OK, List.of(), PhotoCaptionPolicy.NORMAL, "v1", NOW, NOW
        );
        when(jobRepository.findByFieldRecordIdAndStageForUpdate(RECORD_ID, PhotoJobStage.QUALITY_CHECK))
                .thenReturn(Optional.of(done));
        assertThatThrownBy(() -> service.cancel(STUDY_ID, AUTHOR_ID, RECORD_ID))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FIELD_PHOTO_JOB_CANCEL_NOT_ALLOWED);
    }

    @Test
    void 재촬영_선택은_검토_필요_상태에서만_저장된다() {
        PhotoJobService service = service(true);
        assertThatThrownBy(() -> service.decide(STUDY_ID, AUTHOR_ID, RECORD_ID, PhotoQualityDecision.RETAKE))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FIELD_PHOTO_JOB_DECISION_NOT_ALLOWED);

        job.completeQualityCheck(
                PhotoQualityVerdict.RETAKE_RECOMMENDED, List.of("TOO_DARK"),
                PhotoCaptionPolicy.UNCERTAIN_ONLY, "v1", NOW, NOW
        );
        PhotoJobService.Result saved =
                service.decide(STUDY_ID, AUTHOR_ID, RECORD_ID, PhotoQualityDecision.RETAKE);

        assertThat(saved.responseCode()).isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_DECISION_SAVED);
        assertThat(saved.response().status()).isEqualTo(PhotoJobStatus.CANCELED);
        assertThat(saved.response().quality().issues()).containsExactly("TOO_DARK");
        assertThat(service.decide(STUDY_ID, AUTHOR_ID, RECORD_ID, PhotoQualityDecision.RETAKE).responseCode())
                .isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_DECISION_ALREADY_SAVED);
        assertThatThrownBy(() -> service.decide(STUDY_ID, AUTHOR_ID, RECORD_ID, PhotoQualityDecision.USE_AS_IS))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FIELD_PHOTO_JOB_DECISION_NOT_ALLOWED);
    }

    private PhotoJobService service(boolean enabled) {
        return new PhotoJobService(
                accessService,
                recordRepository,
                jobRepository,
                enqueuer,
                PhotoJobPropertiesFixture.properties(enabled, 10, 3),
                Clock.fixed(NOW.plusSeconds(5).toInstant(), ZoneOffset.UTC)
        );
    }
}
