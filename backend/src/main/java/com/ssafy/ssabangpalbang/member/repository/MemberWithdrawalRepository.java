package com.ssafy.ssabangpalbang.member.repository;

import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawal;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface MemberWithdrawalRepository
        extends JpaRepository<MemberWithdrawal, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT w
            FROM MemberWithdrawal w
            WHERE w.memberId = :memberId
              AND w.status = :status
            """)
    Optional<MemberWithdrawal> findForUpdateByMemberIdAndStatus(
            @Param("memberId") Long memberId,
            @Param("status") MemberWithdrawalStatus status
    );

    @Query("""
            SELECT COUNT(w) > 0
            FROM MemberWithdrawal w
            JOIN Member m ON m.id = w.memberId
            WHERE m.email = :email
              AND w.status = com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalStatus.PENDING
            """)
    boolean existsPendingByMemberEmail(@Param("email") String email);

    boolean existsByMemberIdAndStatus(
            Long memberId,
            MemberWithdrawalStatus status
    );

    boolean existsByMemberIdAndStatusAndPurgeScheduledAtAfter(
            Long memberId,
            MemberWithdrawalStatus status,
            Instant now
    );

    @Query(
            value = """
                    SELECT id
                    FROM member_withdrawal
                    WHERE status = 'PENDING'
                      AND purge_scheduled_at <= :now
                    ORDER BY purge_scheduled_at, id
                    LIMIT :limit
                    """,
            nativeQuery = true
    )
    List<Long> findPurgeDueIds(
            @Param("now") Instant now,
            @Param("limit") int limit
    );

    /**
     * 복구 요청이나 다른 서버의 스케줄러가 잡은 행은 기다리지 않고 건너뛴다.
     */
    @Query(
            value = """
                    SELECT *
                    FROM member_withdrawal
                    WHERE id = :id
                      AND status = 'PENDING'
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    Optional<MemberWithdrawal> findPendingByIdForUpdateSkipLocked(
            @Param("id") Long id
    );
}
