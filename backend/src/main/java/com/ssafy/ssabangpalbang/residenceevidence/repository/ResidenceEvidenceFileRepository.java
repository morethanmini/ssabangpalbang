package com.ssafy.ssabangpalbang.residenceevidence.repository;

import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceFile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ResidenceEvidenceFileRepository extends JpaRepository<ResidenceEvidenceFile, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM ResidenceEvidenceFile f WHERE f.id = :id")
    Optional<ResidenceEvidenceFile> findByIdForUpdate(@Param("id") Long id);

    /** 파기 시각이 지났고 아직 지우지 않은 행(idx_residence_evidence_file_destroy_due). */
    @Query(
            value = """
                    SELECT id
                    FROM residence_evidence_file
                    WHERE destroy_after <= :now
                      AND destroyed_at IS NULL
                    ORDER BY destroy_after, id
                    LIMIT :limit
                    """,
            nativeQuery = true
    )
    List<Long> findDestroyDueIds(
            @Param("now") Instant now,
            @Param("limit") int limit
    );

    /**
     * 다른 서버의 파기 작업이 잡은 행은 기다리지 않고 건너뛴다. 잠금은 게이트웨이 삭제가 끝나 커밋할 때까지 유지된다.
     */
    @Query(
            value = """
                    SELECT *
                    FROM residence_evidence_file
                    WHERE id = :id
                      AND destroy_after <= :now
                      AND destroyed_at IS NULL
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    Optional<ResidenceEvidenceFile> findDestroyDueByIdForUpdateSkipLocked(
            @Param("id") Long id,
            @Param("now") Instant now
    );
}
