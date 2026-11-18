package com.ssafy.ssabangpalbang.fieldvisit.photojob.repository;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface PhotoJobRepository extends JpaRepository<PhotoJob, Long> {

    Optional<PhotoJob> findByFieldRecordIdAndStage(
            Long fieldRecordId,
            PhotoJobStage stage
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select job
            from PhotoJob job
            where job.fieldRecordId = :fieldRecordId
              and job.stage = :stage
            """)
    Optional<PhotoJob> findByFieldRecordIdAndStageForUpdate(
            @Param("fieldRecordId") Long fieldRecordId,
            @Param("stage") PhotoJobStage stage
    );

    /** BE-076: 같은 사진을 함께 쓰는 기록들 중 하나가 가진 작업. */
    @Query("""
            select job
            from PhotoJob job
            where job.fieldRecordId in :fieldRecordIds
              and job.stage = :stage
            order by job.id
            """)
    List<PhotoJob> findByFieldRecordIdInAndStage(
            @Param("fieldRecordIds") List<Long> fieldRecordIds,
            @Param("stage") PhotoJobStage stage
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select job
            from PhotoJob job
            where job.fieldRecordId in :fieldRecordIds
              and job.stage = :stage
            order by job.id
            """)
    List<PhotoJob> findByFieldRecordIdInAndStageForUpdate(
            @Param("fieldRecordIds") List<Long> fieldRecordIds,
            @Param("stage") PhotoJobStage stage
    );

    /** BE-076: 사진 초안 분석 단계 작업(초안·단계마다 하나). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select job
            from PhotoJob job
            where job.draftId = :draftId
              and job.stage = :stage
            """)
    Optional<PhotoJob> findByDraftIdAndStageForUpdate(
            @Param("draftId") Long draftId,
            @Param("stage") PhotoJobStage stage
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from PhotoJob job where job.draftId = :draftId order by job.id")
    List<PhotoJob> findByDraftIdForUpdate(@Param("draftId") Long draftId);

    /** BE-076: GPU 워커가 맡을 다음 관찰 작업. 워커 여러 대가 같은 작업을 맡지 않게 잠긴 행은 건너뛴다. */
    @Query(value = """
            SELECT *
            FROM photo_job
            WHERE stage = 'OBSERVATION' AND status = 'PENDING'
            ORDER BY id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<PhotoJob> findNextPendingObservationForUpdate();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from PhotoJob job where job.jobId = :jobId")
    Optional<PhotoJob> findByJobIdForUpdate(@Param("jobId") String jobId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from PhotoJob job where job.id = :id")
    Optional<PhotoJob> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select job.id
            from PhotoJob job
            where job.status = com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus.PENDING
              and job.lastDispatchedAt is not null
              and job.lastDispatchedAt <= :cutoff
            order by job.lastDispatchedAt, job.id
            """)
    List<Long> findStalePendingIds(
            @Param("cutoff") OffsetDateTime cutoff,
            Pageable pageable
    );

    @Query("""
            select job.id
            from PhotoJob job
            where job.status = com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus.PROCESSING
              and job.updatedAt <= :cutoff
            order by job.updatedAt, job.id
            """)
    List<Long> findStaleProcessingIds(
            @Param("cutoff") OffsetDateTime cutoff,
            Pageable pageable
    );
}
