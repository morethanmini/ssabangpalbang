package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutbox;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobOutboxRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldSessionRepository;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhotoJobEnqueuerTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 10, 22, 11, 0, 0, 0, ZoneOffset.UTC);

    private PhotoJobRepository jobRepository;
    private FieldRecordRepository recordRepository;
    private PhotoJobOutboxRepository outboxRepository;
    private FieldSessionRepository sessionRepository;
    private FileMetaRepository fileMetaRepository;

    @BeforeEach
    void setUp() {
        jobRepository = mock(PhotoJobRepository.class);
        recordRepository = mock(FieldRecordRepository.class);
        outboxRepository = mock(PhotoJobOutboxRepository.class);
        sessionRepository = mock(FieldSessionRepository.class);
        fileMetaRepository = mock(FileMetaRepository.class);
        when(jobRepository.save(any(PhotoJob.class))).thenAnswer(invocation -> {
            PhotoJob job = invocation.getArgument(0);
            ReflectionTestUtils.setField(job, "id", 10L);
            return job;
        });
        FieldSession session = FieldSession.start(7L, Instant.parse("2026-10-22T10:00:00Z"));
        ReflectionTestUtils.setField(session, "id", 100L);
        when(sessionRepository.findById(100L)).thenReturn(Optional.of(session));
        when(fileMetaRepository.findById(300L)).thenReturn(Optional.of(photo(300L)));
        when(fileMetaRepository.findById(301L)).thenReturn(Optional.of(photo(301L)));
    }

    @Test
    void PHOTO_기록이_만들어지면_작업과_발행_대기열을_함께_만든다() {
        enqueuer(true).onRecordCreated(photoRecord(300L));

        ArgumentCaptor<PhotoJob> job = ArgumentCaptor.forClass(PhotoJob.class);
        verify(jobRepository).save(job.capture());
        assertThat(job.getValue().getStudyId()).isEqualTo(7L);
        assertThat(job.getValue().getMemberId()).isEqualTo(42L);
        assertThat(job.getValue().getJobId()).startsWith("pjob-");
        ArgumentCaptor<PhotoJobOutbox> outbox = ArgumentCaptor.forClass(PhotoJobOutbox.class);
        verify(outboxRepository).save(outbox.capture());
        assertThat(outbox.getValue().getObjectKey()).isEqualTo("photo/300.jpg");
        assertThat(outbox.getValue().getAttemptNo()).isEqualTo(1);
    }

    @Test
    void 꺼져_있거나_TEXT_기록이거나_이미_작업이_있으면_만들지_않는다() {
        enqueuer(false).onRecordCreated(photoRecord(300L));
        enqueuer(true).onRecordCreated(textRecord());
        when(jobRepository.findByFieldRecordIdAndStage(900L, PhotoJobStage.QUALITY_CHECK))
                .thenReturn(Optional.of(existingJob()));
        enqueuer(true).onRecordCreated(photoRecord(300L));

        verify(jobRepository, never()).save(any());
        verify(outboxRepository, never()).save(any());
    }

    @Test
    void 사진이_바뀌면_기존_작업을_새_attempt로_다시_대기시킨다() {
        PhotoJob job = existingJob();
        when(jobRepository.findByFieldRecordIdAndStageForUpdate(900L, PhotoJobStage.QUALITY_CHECK))
                .thenReturn(Optional.of(job));

        enqueuer(true).onPhotoReplaced(photoRecord(301L));

        assertThat(job.getPhotoFileId()).isEqualTo(301L);
        assertThat(job.getAttemptNo()).isEqualTo(2);
        ArgumentCaptor<PhotoJobOutbox> outbox = ArgumentCaptor.forClass(PhotoJobOutbox.class);
        verify(outboxRepository).save(outbox.capture());
        assertThat(outbox.getValue().getAttemptNo()).isEqualTo(2);
        assertThat(outbox.getValue().getObjectKey()).isEqualTo("photo/301.jpg");
    }

    @Test
    void 큐가_꺼져_있어도_사진_교체_시_새_사진으로_다시_대기시켜_나중에_처리된다() {
        PhotoJob job = existingJob();
        when(jobRepository.findByFieldRecordIdAndStageForUpdate(900L, PhotoJobStage.QUALITY_CHECK))
                .thenReturn(Optional.of(job));

        enqueuer(false).onPhotoReplaced(photoRecord(301L));

        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.PENDING);
        assertThat(job.getPhotoFileId()).isEqualTo(301L);
        verify(outboxRepository).save(any(PhotoJobOutbox.class));
    }

    @Test
    void 사진_형식_정보가_없어도_기록_저장을_막지_않는다() {
        FileMeta noType = photo(300L);
        ReflectionTestUtils.setField(noType, "contentType", null);
        when(fileMetaRepository.findById(300L)).thenReturn(Optional.of(noType));

        enqueuer(true).onRecordCreated(photoRecord(300L));

        ArgumentCaptor<PhotoJobOutbox> outbox = ArgumentCaptor.forClass(PhotoJobOutbox.class);
        verify(outboxRepository).save(outbox.capture());
        assertThat(outbox.getValue().getContentType())
                .isEqualTo(PhotoJobEnqueuer.UNKNOWN_CONTENT_TYPE);
    }

    @Test
    void 기록이_삭제되면_진행_중인_작업을_취소한다() {
        PhotoJob job = existingJob();
        when(jobRepository.findByFieldRecordIdAndStageForUpdate(900L, PhotoJobStage.QUALITY_CHECK))
                .thenReturn(Optional.of(job));

        enqueuer(true).onRecordDeleted(900L);

        assertThat(job.getStatus()).isEqualTo(PhotoJobStatus.CANCELED);
    }

    private PhotoJobEnqueuer enqueuer(boolean enabled) {
        return new PhotoJobEnqueuer(
                jobRepository,
                recordRepository,
                outboxRepository,
                sessionRepository,
                fileMetaRepository,
                new PhotoJobIdGenerator(),
                PhotoJobPropertiesFixture.properties(enabled, 10, 3),
                Clock.fixed(NOW.toInstant(), ZoneOffset.UTC)
        );
    }

    private static PhotoJob existingJob() {
        PhotoJob job = PhotoJob.create(
                "pjob-existing", 900L, 42L, 7L, 300L, PhotoJobStage.QUALITY_CHECK, NOW
        );
        ReflectionTestUtils.setField(job, "id", 10L);
        return job;
    }

    private static FieldRecord photoRecord(Long photoFileId) {
        FieldRecord record = FieldRecord.createPhoto(
                100L, 501L, 42L, photoFileId, "client-photo", "fp", Instant.now()
        );
        ReflectionTestUtils.setField(record, "id", 900L);
        return record;
    }

    private static FieldRecord textRecord() {
        FieldRecord record = FieldRecord.createText(
                100L, 501L, 42L, "memo", "client-text", "fp", Instant.now()
        );
        ReflectionTestUtils.setField(record, "id", 901L);
        return record;
    }

    private static FileMeta photo(Long id) {
        FileMeta file = FileMeta.pending(
                42L, 7L, FileUsage.FIELD_PHOTO, "a.jpg", "pending/" + id,
                "image/jpeg", 100L, null, Instant.now()
        );
        file.complete("photo/" + id + ".jpg", "image/jpeg", 100L, null, "\"e\"");
        ReflectionTestUtils.setField(file, "id", id);
        return file;
    }
}
