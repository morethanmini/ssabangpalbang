package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FieldRecordRepository extends JpaRepository<FieldRecord, Long> {

    Optional<FieldRecord> findByClientRequestId(String clientRequestId);

    /** FE-007: 같은 녹음에서 같은 내용(항목·문장·범위)으로 이미 반영된 기록. 키가 달라도 중복으로 본다. */
    Optional<FieldRecord> findFirstBySourceRecordIdAndRequestFingerprintAndDeletedAtIsNull(
            Long sourceRecordId,
            String requestFingerprint
    );

    Optional<FieldRecord> findByIdAndSessionId(Long id, Long sessionId);

    /** BE-076: 사진 초안 일괄 적용으로 만든 기록(재요청 때 처음 결과를 다시 돌려줄 때 쓴다). */
    List<FieldRecord> findBySourcePhotoDraftIdAndDeletedAtIsNullOrderByIdAsc(Long sourcePhotoDraftId);

    /** BE-076: 같은 사진 초안에서 같은 사진으로 만든 살아 있는 PHOTO 기록들(품질 점검 작업을 함께 쓴다). */
    @Query("""
            SELECT r
            FROM FieldRecord r
            WHERE r.sourcePhotoDraftId = :draftId
              AND r.photoFileId = :photoFileId
              AND r.sourceType = com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType.PHOTO
              AND r.deletedAt IS NULL
            ORDER BY r.id ASC
            """)
    List<FieldRecord> findLivePhotoSiblings(
            @Param("draftId") Long draftId,
            @Param("photoFileId") Long photoFileId
    );

    /** {@link #findLivePhotoSiblings}와 같되 행을 잠근다. 잠근 뒤 다시 읽어 그 사이 지워진 기록은 빠진다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r
            FROM FieldRecord r
            WHERE r.sourcePhotoDraftId = :draftId
              AND r.photoFileId = :photoFileId
              AND r.sourceType = com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordSourceType.PHOTO
              AND r.deletedAt IS NULL
            ORDER BY r.id ASC
            """)
    List<FieldRecord> findLivePhotoSiblingsForUpdate(
            @Param("draftId") Long draftId,
            @Param("photoFileId") Long photoFileId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r
            FROM FieldRecord r
            WHERE r.id = :id
              AND r.sessionId = :sessionId
            """)
    Optional<FieldRecord> findByIdAndSessionIdForUpdate(
            @Param("id") Long id,
            @Param("sessionId") Long sessionId
    );

    @Query("""
            SELECT r
            FROM FieldRecord r
            WHERE r.sessionId = :sessionId
              AND r.deletedAt IS NULL
              AND (:mineOnly = false OR r.authorId = :memberId)
              AND (:checklistItemId IS NULL OR r.checklistItemId = :checklistItemId)
              AND (:sourceType IS NULL OR r.sourceType = :sourceType)
              AND (:cursor IS NULL OR r.id < :cursor)
            ORDER BY r.id DESC
            """)
    List<FieldRecord> findPage(
            @Param("sessionId") Long sessionId,
            @Param("memberId") Long memberId,
            @Param("mineOnly") boolean mineOnly,
            @Param("checklistItemId") Long checklistItemId,
            @Param("sourceType") FieldRecordSourceType sourceType,
            @Param("cursor") Long cursor,
            org.springframework.data.domain.Pageable pageable
    );
}
