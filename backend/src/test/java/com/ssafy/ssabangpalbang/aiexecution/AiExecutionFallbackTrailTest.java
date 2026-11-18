package com.ssafy.ssabangpalbang.aiexecution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.*;
import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiSelectResponse;
import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiTimeoutException;
import com.ssafy.ssabangpalbang.fieldvisit.client.FakeChecklistSelectAiClient;
import com.ssafy.ssabangpalbang.fieldvisit.config.FieldVisitAiProperties;
import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistPersonalizationInput;
import com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistFallbackReason;
import com.ssafy.ssabangpalbang.fieldvisit.service.FallbackChecklistProvider;
import com.ssafy.ssabangpalbang.fieldvisit.service.GeneratedChecklistContent;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The fallback facts the history records come from the real catalog selection flow. */
class AiExecutionFallbackTrailTest {
    @Test
    void aiTimeoutFollowedByCatalogFailureKeepsBothReasonsAndCallFact() {
        var selectClient = FakeChecklistSelectAiClient.throwing(
                new ChecklistAiTimeoutException("timeout"));
        var brokenAssembler = new ChecklistCatalogSnapshotAssembler() {
            @Override
            public com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiGenerateResponse
            toGenerateResponse(
                    List<String> codes,
                    ChecklistCatalog catalog,
                    java.util.function.Function<
                            com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogItem, String> reasonFor
            ) {
                throw new ChecklistCatalogException("snapshot failed");
            }
        };
        GeneratedChecklistContent result = service(selectClient, brokenAssembler)
                .resolve(input());
        assertThat(selectClient.getCallCount()).isEqualTo(1);
        assertThat(result.aiCalled()).isTrue();
        assertThat(result.fallbackTier()).isEqualTo("HARDCODED");
        assertThat(result.fallbackTrail()).extracting(step -> step.reason())
                .containsExactly(ChecklistFallbackReason.AI_TIMEOUT,
                        ChecklistFallbackReason.CATALOG_FALLBACK_FAILED);
    }

    @Test
    void invalidSelectionIsAnAiCallWhoseResultWasNotAdopted() {
        var selectClient = FakeChecklistSelectAiClient.returning(
                new ChecklistAiSelectResponse(List.of()));
        GeneratedChecklistContent result = service(selectClient,
                new ChecklistCatalogSnapshotAssembler()).resolve(input());
        assertThat(selectClient.getCallCount()).isEqualTo(1);
        assertThat(result.aiCalled()).isTrue();
        assertThat(result.fallback()).isTrue();
        assertThat(result.fallbackTier()).isEqualTo("CATALOG");
        assertThat(result.fallbackTrail()).hasSize(1);
        assertThat(result.fallbackTrail().get(0).stage()).isEqualTo("CATALOG");
    }

    private static ChecklistCatalogSelectionService service(
            FakeChecklistSelectAiClient selectClient, ChecklistCatalogSnapshotAssembler assembler) {
        FieldVisitAiProperties properties = new FieldVisitAiProperties();
        properties.setCatalogSelectionEnabled(true);
        properties.setCatalogShortlistSize(50);
        properties.setCatalogTargetItemCount(25);
        return new ChecklistCatalogSelectionService(properties,
                new ChecklistCatalogLoader(new ObjectMapper().findAndRegisterModules(),
                        new DefaultResourceLoader(), new ChecklistCatalogValidator(), properties),
                new ChecklistCatalogFilter(), new ChecklistCandidateScorer(),
                new ChecklistShortlistSelector(), selectClient,
                new ChecklistSelectResponseValidator(), assembler,
                new FallbackChecklistProvider(), (apartmentId, studyId, source) -> java.util.Map.of());
    }

    private static ChecklistPersonalizationInput input() {
        return new ChecklistPersonalizationInput(
                new ChecklistPersonalizationInput.MemberOnboardingSection(
                        "RESIDENCE", "SINGLE", true, true,
                        List.of("TRANSPORT", "SAFETY"), "THIRTIES"),
                new ChecklistPersonalizationInput.ApartmentSection(
                        1L, "단지", "서울", "강남구", "역삼동", 500, "201501", 300),
                new ChecklistPersonalizationInput.StudySection(7L, "RESIDENCE", "임장 목표"));
    }
}
