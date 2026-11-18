package com.ssafy.ssabangpalbang.fieldvisit.stt.service;

import com.ssafy.ssabangpalbang.fieldvisit.stt.repository.SttAudioExpiryQueryRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.MediaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@JdbcTest
@Import(SttAudioExpiryQueryRepository.class)
class SttAudioExpirySchedulerTest {

    private static final Instant NOW = Instant.parse("2026-10-29T03:00:00Z");
    private static final Long OWNER_ID = 3L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SttAudioExpiryQueryRepository repository;

    private final MediaService mediaService = mock(MediaService.class);

    private SttAudioExpiryScheduler scheduler;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS file_meta (
                    id BIGINT PRIMARY KEY,
                    owner_id BIGINT NOT NULL,
                    file_usage VARCHAR(30) NOT NULL,
                    upload_status VARCHAR(20) NOT NULL,
                    deleted_at TIMESTAMP WITH TIME ZONE,
                    expires_at TIMESTAMP WITH TIME ZONE
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS stt_job (
                    id BIGINT PRIMARY KEY,
                    audio_file_id BIGINT NOT NULL,
                    status VARCHAR(20) NOT NULL
                )
                """);
        jdbcTemplate.update("DELETE FROM stt_job");
        jdbcTemplate.update("DELETE FROM file_meta");
        scheduler = new SttAudioExpiryScheduler(
                repository,
                mediaService,
                Clock.fixed(NOW, ZoneId.of("Asia/Seoul"))
        );
    }

    @Test
    void deletesExpiredAudioOfFailedJob() {
        insertAudio(1L, NOW.minus(Duration.ofHours(1)));
        insertJob(1L, "FAILED");
        insertAudio(2L, NOW.minus(Duration.ofMinutes(1)));
        insertAudio(3L, NOW.plus(Duration.ofHours(1)));
        insertFile(4L, "STT_AUDIO", "COMPLETED", NOW.minus(Duration.ofHours(1)), NOW);
        insertFile(5L, "FIELD_PHOTO", "COMPLETED", NOW.minus(Duration.ofHours(1)), null);
        insertFile(6L, "STT_AUDIO", "PENDING", NOW.minus(Duration.ofHours(1)), null);

        scheduler.deleteExpiredAudio();

        verify(mediaService).delete(OWNER_ID, 1L);
        verify(mediaService).delete(OWNER_ID, 2L);
        verify(mediaService, never()).delete(OWNER_ID, 3L);
        verify(mediaService, never()).delete(OWNER_ID, 4L);
        verify(mediaService, never()).delete(OWNER_ID, 5L);
        verify(mediaService, never()).delete(OWNER_ID, 6L);
    }

    @Test
    void skipsAudioOfActiveJob() {
        insertAudio(1L, NOW.minus(Duration.ofHours(1)));
        insertJob(1L, "PROCESSING");
        insertAudio(2L, NOW.minus(Duration.ofHours(1)));
        insertJob(2L, "PENDING");
        insertAudio(3L, NOW.minus(Duration.ofHours(1)));
        insertJob(3L, "DONE");

        scheduler.deleteExpiredAudio();

        verify(mediaService, never()).delete(OWNER_ID, 1L);
        verify(mediaService, never()).delete(OWNER_ID, 2L);
        verify(mediaService).delete(OWNER_ID, 3L);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void retriesOnNextRunWhenGatewayFails(CapturedOutput output) {
        insertAudio(1L, NOW.minus(Duration.ofHours(2)));
        insertAudio(2L, NOW.minus(Duration.ofHours(1)));
        when(mediaService.delete(OWNER_ID, 1L))
                .thenThrow(new BusinessException(ErrorCode.MEDIA_GATEWAY_UNAVAILABLE));

        scheduler.deleteExpiredAudio();
        scheduler.deleteExpiredAudio();

        // 실패한 파일은 남아 다음 주기에 다시 고르고, 뒤 파일 삭제는 막지 않는다.
        verify(mediaService, times(2)).delete(OWNER_ID, 1L);
        verify(mediaService, times(2)).delete(OWNER_ID, 2L);
        verify(mediaService, times(4)).delete(anyLong(), anyLong());
        assertThat(output.getOut() + output.getErr())
                .contains("[stt-audio-expiry]")
                .contains("fileId=1")
                .contains("BusinessException");
    }

    private void insertAudio(Long id, Instant expiresAt) {
        insertFile(id, "STT_AUDIO", "COMPLETED", expiresAt, null);
    }

    private void insertFile(
            Long id,
            String fileUsage,
            String uploadStatus,
            Instant expiresAt,
            Instant deletedAt
    ) {
        jdbcTemplate.update("""
                        INSERT INTO file_meta(
                            id, owner_id, file_usage, upload_status, deleted_at, expires_at
                        ) VALUES (?, ?, ?, ?, ?, ?)
                        """,
                id,
                OWNER_ID,
                fileUsage,
                uploadStatus,
                deletedAt == null ? null : Timestamp.from(deletedAt),
                Timestamp.from(expiresAt)
        );
    }

    private void insertJob(Long audioFileId, String status) {
        jdbcTemplate.update(
                "INSERT INTO stt_job(id, audio_file_id, status) VALUES (?, ?, ?)",
                audioFileId + 100,
                audioFileId,
                status
        );
    }
}
