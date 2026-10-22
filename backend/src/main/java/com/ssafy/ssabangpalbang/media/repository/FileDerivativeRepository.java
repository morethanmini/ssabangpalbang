package com.ssafy.ssabangpalbang.media.repository;

import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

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
}
