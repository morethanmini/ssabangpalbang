package com.ssafy.ssabangpalbang.fieldvisit.catalog;

import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistPersonalizationInput;

import java.util.List;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 점수화·shortlist에 사용하는 개인화 컨텍스트다.
 *
 * <p>단지 신호(AI-009 단지 특성, AI-010 과거 리포트 주의 분류)는 점수에 더하고, 그 신호 때문에 새로 뽑힌 항목에만
 * 선택 이유를 붙인다. {@link #traitFreeSelection()}은 단지 신호를 뺀 같은 조건으로 골랐을 때의 항목 코드다.</p>
 */
public record ChecklistSelectionContext(
        ChecklistPersonalizationInput personalization,
        List<String> selectedCatalogPriorities,
        String mappedPurpose,
        int shortlistSize,
        int targetItemCount,
        Set<ApartmentTrait> apartmentTraits,
        Set<String> traitFreeSelection,
        Map<String, PastReportCaution> pastCautions
) {

    public ChecklistSelectionContext {
        Objects.requireNonNull(personalization);
        selectedCatalogPriorities = List.copyOf(selectedCatalogPriorities);
        apartmentTraits = apartmentTraits == null || apartmentTraits.isEmpty()
                ? Set.of()
                : Set.copyOf(EnumSet.copyOf(apartmentTraits));
        traitFreeSelection = traitFreeSelection == null ? Set.of() : Set.copyOf(traitFreeSelection);
        pastCautions = pastCautions == null ? Map.of() : Map.copyOf(pastCautions);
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
                apartmentTraits, Set.of(), Map.of());
    }

    public ChecklistSelectionContext(
            ChecklistPersonalizationInput personalization,
            List<String> selectedCatalogPriorities,
            String mappedPurpose,
            int shortlistSize,
            int targetItemCount
    ) {
        this(personalization, selectedCatalogPriorities, mappedPurpose, shortlistSize, targetItemCount,
                Set.of(), Set.of(), Map.of());
    }

    public boolean hasSiteSignals() {
        return !apartmentTraits.isEmpty() || !pastCautions.isEmpty();
    }

    /** 단지 신호(단지 특성·과거 주의 분류)를 뺀 같은 조건(단지 특성 이유 판단용 기준선). */
    public ChecklistSelectionContext withoutApartmentTraits() {
        return new ChecklistSelectionContext(personalization, selectedCatalogPriorities, mappedPurpose,
                shortlistSize, targetItemCount, Set.of(), Set.of(), Map.of());
    }

    /** 단지 신호 없이 골랐을 때의 항목 코드. 이 안에 있는 항목은 단지 신호 때문에 들어간 것이 아니다. */
    public ChecklistSelectionContext withTraitFreeSelection(Set<String> itemCodes) {
        return new ChecklistSelectionContext(personalization, selectedCatalogPriorities, mappedPurpose,
                shortlistSize, targetItemCount, apartmentTraits, itemCodes, pastCautions);
    }

    /** AI-010: 같은 단지 과거 리포트에서 주의 의견이 나온 분류(카탈로그 분류 코드 기준). */
    public ChecklistSelectionContext withPastCautions(Map<String, PastReportCaution> cautions) {
        return new ChecklistSelectionContext(personalization, selectedCatalogPriorities, mappedPurpose,
                shortlistSize, targetItemCount, apartmentTraits, traitFreeSelection, cautions);
    }

    public PastReportCaution pastCautionFor(ChecklistCatalogItem item) {
        return item.categoryCode() == null ? null : pastCautions.get(item.categoryCode());
    }

    /**
     * 화면에 보일 선택 이유.
     *
     * <ul>
     *   <li>과거 리포트 주의(AI-010): 그 분류에 실제로 주의 의견이 있었으므로, 원래 뽑혔을 항목이라도 재확인 이유와
     *       출처 방문일을 붙인다(과거 출처와 재확인 항목 연결).</li>
     *   <li>단지 특성(AI-009): 공공데이터로 짐작한 것이라, 공통 핵심 항목이나 단지 신호 없이도 골랐을
     *       항목({@link #traitFreeSelection()})에는 붙이지 않는다.</li>
     * </ul>
     */
    public String apartmentReasonFor(ChecklistCatalogItem item) {
        PastReportCaution caution = pastCautionFor(item);
        if (caution != null) {
            return caution.reason();
        }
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
