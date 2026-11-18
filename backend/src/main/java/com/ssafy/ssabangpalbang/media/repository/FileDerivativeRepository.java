package com.ssafy.ssabangpalbang.media.repository;

import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface FileDerivativeRepository
        extends Repository<FileDerivative, Long> {

    FileDerivative save(FileDerivative derivative);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT derivative
            FROM FileDerivative derivative
            WHERE derivative.id = :derivativeId
            """)
    Optional<FileDerivative> findByIdForUpdate(
            @Param("derivativeId") Long derivativeId
    );

    @Query("""
            SELECT COALESCE(MAX(derivative.version), 0)
            FROM FileDerivative derivative
            WHERE derivative.sourceFileId = :sourceFileId
              AND derivative.kind = :kind
            """)
    int findMaxVersion(
            @Param("sourceFileId") Long sourceFileId,
            @Param("kind") FileDerivativeKind kind
    );

    boolean existsByDerivativeFileId(Long derivativeFileId);

    boolean existsBySourceFileId(Long sourceFileId);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM field_record
                WHERE photo_file_id = :fileId
            )
            """, nativeQuery = true)
    boolean isUsedAsFieldRecordPhoto(@Param("fileId") Long fileId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT derivative
            FROM FileDerivative derivative
            WHERE derivative.sourceFileId = :sourceFileId
            ORDER BY derivative.id ASC
            """)
    List<FileDerivative> findAllBySourceFileIdForUpdate(
            @Param("sourceFileId") Long sourceFileId
    );

    Optional<FileDerivative>
            findFirstBySourceFileIdAndKindAndStatusOrderByVersionDesc(
                    Long sourceFileId,
                    FileDerivativeKind kind,
                    FileDerivativeStatus status
            );

    Optional<FileDerivative> findById(Long id);

    boolean existsBySourceFileIdAndKind(Long sourceFileId, FileDerivativeKind kind);

    /**
     * AI-002 처리기가 맡을 수 있는 공개 사본 작업 1건을 잠근다. 다른 처리기가 이미
     * 잠근 행은 건너뛰어(SKIP LOCKED) 같은 작업을 두 곳이 맡지 않는다.
     */
    @Query(value = """
            SELECT d.id
            FROM file_derivative d
            WHERE d.derivative_kind = 'PUBLIC_REDACTED'
              AND d.status = 'PENDING'
              AND (d.lease_expires_at IS NULL OR d.lease_expires_at <= :now)
            ORDER BY d.id
            LIMIT 1
            FOR UPDATE OF d SKIP LOCKED
            """, nativeQuery = true)
    Optional<Long> lockNextClaimableRedactionId(@Param("now") Instant now);

    /**
     * 아직 공개 사본 작업이 없는 현장 기록 원본 사진 1장을 잠근다(최근 기록 우선).
     */
    @Query(value = """
            SELECT fm.id
            FROM field_record fr
            JOIN file_meta fm ON fm.id = fr.photo_file_id
            WHERE fr.source_type = 'PHOTO'
              AND fr.deleted_at IS NULL
              AND fm.file_usage = 'FIELD_PHOTO'
              AND fm.upload_status = 'COMPLETED'
              AND fm.content_type IN ('image/jpeg', 'image/png', 'image/webp')
              AND fm.deleted_at IS NULL
              AND NOT EXISTS (
                  SELECT 1
                  FROM file_derivative d
                  WHERE d.source_file_id = fm.id
                    AND d.derivative_kind = 'PUBLIC_REDACTED'
              )
              AND NOT EXISTS (
                  SELECT 1
                  FROM file_derivative copy
                  WHERE copy.derivative_file_id = fm.id
                     OR copy.upload_file_id = fm.id
              )
            ORDER BY fr.id DESC
            LIMIT 1
            FOR UPDATE OF fm SKIP LOCKED
            """, nativeQuery = true)
    Optional<Long> lockNextUnredactedPhotoId();
}
