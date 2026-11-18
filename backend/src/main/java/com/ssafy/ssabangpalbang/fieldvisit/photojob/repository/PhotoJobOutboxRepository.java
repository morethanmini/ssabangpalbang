package com.ssafy.ssabangpalbang.fieldvisit.photojob.repository;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutbox;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobOutboxStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface PhotoJobOutboxRepository
        extends JpaRepository<PhotoJobOutbox, Long> {

    @Query("""
            select outbox.id
            from PhotoJobOutbox outbox
            where outbox.status = :status
              and outbox.nextAttemptAt <= :now
            order by outbox.nextAttemptAt, outbox.id
            """)
    List<Long> findReadyIds(
            @Param("status") PhotoJobOutboxStatus status,
            @Param("now") OffsetDateTime now,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select outbox from PhotoJobOutbox outbox where outbox.id = :id")
    Optional<PhotoJobOutbox> findByIdForUpdate(@Param("id") Long id);

    Optional<PhotoJobOutbox> findByJobIdAndAttemptNo(String jobId, int attemptNo);
}
