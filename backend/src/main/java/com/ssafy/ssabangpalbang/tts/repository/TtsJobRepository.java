package com.ssafy.ssabangpalbang.tts.repository;

import com.ssafy.ssabangpalbang.tts.domain.TtsJob;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface TtsJobRepository extends JpaRepository<TtsJob, Long> {

    Optional<TtsJob> findByTextHash(String textHash);

    /**
     * 없으면 대기 작업을 만들고, 있으면 요청 시각만 갱신한다. 실패한 지 retryBefore보다 오래된 작업은
     * 다시 대기로 돌려 한 번 더 만들어 본다(GPU가 잠시 꺼져 있었던 경우).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO tts_job (text_hash, voice, text_content, status, owner_id, requested_at, created_at, updated_at)
            VALUES (:textHash, :voice, :text, 'PENDING', :ownerId, :now, :now, :now)
            ON CONFLICT (text_hash) DO UPDATE SET
                requested_at = EXCLUDED.requested_at,
                status = CASE WHEN tts_job.status = 'FAILED' AND tts_job.finished_at < :retryBefore
                              THEN 'PENDING' ELSE tts_job.status END,
                attempt_count = CASE WHEN tts_job.status = 'FAILED' AND tts_job.finished_at < :retryBefore
                                     THEN 0 ELSE tts_job.attempt_count END,
                updated_at = EXCLUDED.updated_at
            """, nativeQuery = true)
    void upsertRequest(
            @Param("textHash") String textHash,
            @Param("voice") String voice,
            @Param("text") String text,
            @Param("ownerId") Long ownerId,
            @Param("now") Instant now,
            @Param("retryBefore") Instant retryBefore
    );

    /** 맡을 작업 하나: 대기 중이거나 임대가 끝난 작업 중 가장 최근에 요청된 것. 다른 워커가 잡은 행은 건너뛴다. */
    @Query(value = """
            SELECT *
            FROM tts_job
            WHERE (status = 'PENDING' OR (status = 'PROCESSING' AND lease_expires_at <= :now))
              AND requested_at >= :requestedAfter
            ORDER BY requested_at DESC, id DESC
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<TtsJob> findNextClaimableForUpdate(
            @Param("now") Instant now,
            @Param("requestedAfter") Instant requestedAfter
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from TtsJob job where job.id = :id")
    Optional<TtsJob> findByIdForUpdate(@Param("id") Long id);
}
