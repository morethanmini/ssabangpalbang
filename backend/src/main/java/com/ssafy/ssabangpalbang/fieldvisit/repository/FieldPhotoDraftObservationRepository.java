package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftObservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FieldPhotoDraftObservationRepository extends JpaRepository<FieldPhotoDraftObservation, Long> {

    List<FieldPhotoDraftObservation> findByDraftIdOrderByDisplayOrderAsc(Long draftId);

    boolean existsByDraftId(Long draftId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM FieldPhotoDraftObservation o WHERE o.draftId = :draftId")
    void deleteByDraftId(@Param("draftId") Long draftId);
}
