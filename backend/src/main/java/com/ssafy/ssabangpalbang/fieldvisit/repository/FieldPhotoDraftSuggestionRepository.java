package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftSuggestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FieldPhotoDraftSuggestionRepository extends JpaRepository<FieldPhotoDraftSuggestion, Long> {

    List<FieldPhotoDraftSuggestion> findByDraftIdOrderByDisplayOrderAsc(Long draftId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM FieldPhotoDraftSuggestion s WHERE s.draftId = :draftId")
    void deleteByDraftId(@Param("draftId") Long draftId);
}
