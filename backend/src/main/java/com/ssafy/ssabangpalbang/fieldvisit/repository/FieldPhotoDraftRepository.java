package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraft;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface FieldPhotoDraftRepository extends JpaRepository<FieldPhotoDraft, Long> {

    Optional<FieldPhotoDraft> findByClientRequestId(String clientRequestId);

    Optional<FieldPhotoDraft> findByIdAndSessionIdAndMemberId(Long id, Long sessionId, Long memberId);

    boolean existsByApplyRequestId(String applyRequestId);

    /** 같은 사진의 취소하지 않은 초안. 키를 바꿔 다시 접수해도 이 초안을 돌려준다. */
    @Query("""
            SELECT d
            FROM FieldPhotoDraft d
            WHERE d.sessionId = :sessionId
              AND d.memberId = :memberId
              AND d.photoFileId = :photoFileId
              AND d.status <> com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftStatus.CANCELED
            """)
    Optional<FieldPhotoDraft> findActiveByPhoto(
            @Param("sessionId") Long sessionId,
            @Param("memberId") Long memberId,
            @Param("photoFileId") Long photoFileId
    );

    /** 같은 초안의 적용·취소가 동시에 와도 하나만 통과하도록 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT d
            FROM FieldPhotoDraft d
            WHERE d.id = :id
              AND d.sessionId = :sessionId
              AND d.memberId = :memberId
            """)
    Optional<FieldPhotoDraft> findByIdAndSessionIdAndMemberIdForUpdate(
            @Param("id") Long id,
            @Param("sessionId") Long sessionId,
            @Param("memberId") Long memberId
    );

    /** BE-076: AI 분석 결과를 반영할 때 적용·취소와 겹치지 않게 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM FieldPhotoDraft d WHERE d.id = :id")
    Optional<FieldPhotoDraft> findByIdForUpdate(@Param("id") Long id);
}
