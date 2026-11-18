package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordTranscriptSegment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FieldRecordTranscriptSegmentRepository
        extends JpaRepository<FieldRecordTranscriptSegment, Long> {

    List<FieldRecordTranscriptSegment> findByFieldRecordIdOrderBySeq(Long fieldRecordId);

    @Modifying
    @Query("""
            DELETE FROM FieldRecordTranscriptSegment s
            WHERE s.fieldRecordId = :fieldRecordId
            """)
    int deleteByFieldRecordId(@Param("fieldRecordId") Long fieldRecordId);
}
