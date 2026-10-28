package com.ssafy.ssabangpalbang.fieldvisit.catalog;

import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistPersonalizationInput;

import java.util.List;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * 점수화·shortlist에 사용하는 개인화 컨텍스트다.
 */
public record ChecklistSelectionContext(
        ChecklistPersonalizationInput personalization,
        List<String> selectedCatalogPriorities,
        String mappedPurpose,
        int shortlistSize,
        int targetItemCount,
        Set<ApartmentTrait> apartmentTraits,
        Set<String> traitFreeSelection
) {

    public ChecklistSelectionContext {
        Objects.requireNonNull(personalization);
        selectedCatalogPriorities = List.copyOf(selectedCatalogPriorities);
        apartmentTraits = apartmentTraits == null || apartmentTraits.isEmpty()
                ? Set.of()
                : Set.copyOf(EnumSet.copyOf(apartmentTraits));
        traitFreeSelection = traitFreeSelection == null ? Set.of() : Set.copyOf(traitFreeSelection);
    }

    public ChecklistSelectionContext(
            ChecklistPersonalizationInput personalization,
            List<String> selectedCatalogPriorities,
            String mappedPurpose,
            int shortlistSize,
            int targetItemCount,
            Set<ApartmentTrait> apartmentTraits
    ) {
        this(personalization, selectedCatalogPriorities, mappedPurpose, shortlistSize, targetItemCount,
                apartmentTraits, Set.of());
    }

    public ChecklistSelectionContext(
            ChecklistPersonalizationInput personalization,
            List<String> selectedCatalogPriorities,
            String mappedPurpose,
            int shortlistSize,
            int targetItemCount
    ) {
        this(personalization, selectedCatalogPriorities, mappedPurpose, shortlistSize, targetItemCount,
                Set.of(), Set.of());
    }

    /** 단지 특성을 뺀 같은 조건(선택 이유 판단용 기준선). */
    public ChecklistSelectionContext withoutApartmentTraits() {
        return new ChecklistSelectionContext(personalization, selectedCatalogPriorities, mappedPurpose,
                shortlistSize, targetItemCount, Set.of(), Set.of());
    }

    /** 단지 특성 없이 골랐을 때의 항목 코드. 이 안에 있는 항목은 특성 때문에 들어간 것이 아니다. */
    public ChecklistSelectionContext withTraitFreeSelection(Set<String> itemCodes) {
        return new ChecklistSelectionContext(personalization, selectedCatalogPriorities, mappedPurpose,
                shortlistSize, targetItemCount, apartmentTraits, itemCodes);
    }

    /**
     * AI-009: 이 항목이 단지 특성 때문에 들어갔다면 그 이유(특성 선언 순서상 첫 번째). 공통 핵심 항목이거나
     * 단지 특성 없이도 골랐을 항목({@link #traitFreeSelection()})이면 null.
     */
    public String apartmentReasonFor(ChecklistCatalogItem item) {
        if (apartmentTraits.isEmpty()
                || item.isCommonCoreFlag()
                || traitFreeSelection.contains(item.itemCode())) {
            return null;
        }
        return apartmentTraits.stream()
                .sorted()
                .filter(trait -> trait.matches(item))
                .map(ApartmentTrait::reason)
                .findFirst()
                .orElse(null);
    }

    public boolean hasVehicle() {
        return Boolean.TRUE.equals(personalization.member().hasVehicle());
    }

    public boolean hasChildren() {
        return Boolean.TRUE.equals(personalization.member().hasChildren());
    }
}
