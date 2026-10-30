package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldPhotoDraftSuggestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FieldPhotoDraftSuggestionRepository extends JpaRepository<FieldPhotoDraftSuggestion, Long> {

    List<FieldPhotoDraftSuggestion> findByDraftIdOrderByDisplayOrderAsc(Long draftId);
}
