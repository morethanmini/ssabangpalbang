package com.ssafy.ssabangpalbang.fieldvisit.service;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionRecorder;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionSavepoint;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionWriter;
import com.ssafy.ssabangpalbang.aiexecution.AiCallDisclosure;
import com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayService;
import com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import com.ssafy.ssabangpalbang.fieldvisit.dto.response.ChecklistDetailResponse;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogSelectionService;
import com.ssafy.ssabangpalbang.fieldvisit.client.FakeChecklistAiClient;
import com.ssafy.ssabangpalbang.fieldvisit.config.FieldVisitAiProperties;
import static org.mockito.Mockito.mock;
import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiGenerateResponse;
import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiConnectionException;
import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiResponseValidator;
import com.ssafy.ssabangpalbang.fieldvisit.domain.Checklist;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistGenerationStage;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldParticipant;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistPersonalizationInput;
import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistAnswerRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordCountRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChecklistServiceTest {

    private static final String ATTEMPT_ID = "attempt-1";

    @Mock FieldVisitAccessService accessService;
    @Mock ChecklistPersonalizationReader personalizationReader;
    @Mock ChecklistWriter checklistWriter;
    @Mock ChecklistRepository checklistRepository;
    @Mock ChecklistItemRepository checklistItemRepository;
    @Mock ChecklistAnswerRepository checklistAnswerRepository;
    @Mock FieldRecordCountRepository fieldRecordCountRepository;
    @Mock ChecklistGenerationProgressService generationProgressService;
    @Mock FieldSession session;
    @Mock FieldParticipant participant;
    @Mock Checklist existingChecklist;
    @Mock AiExecutionRecorder executionRecorder;
    @Mock AiGenerationDisplayService aiGenerationDisplayService;

    private static final AiExecutionWriter.ChecklistStart START =
            new AiExecutionWriter.ChecklistStart(9L, 1, true, "delivery");

    private ChecklistService service;
    private FakeChecklistAiClient aiClient;
    private FallbackChecklistProvider fallbackProvider;

    @BeforeEach
    void setUp() {
        fallbackProvider = new FallbackChecklistProvider();
        aiClient = FakeChecklistAiClient.returning(new ChecklistAiGenerateResponse(List.of(
                new ChecklistAiGenerateResponse.Item("교통", "역", "확인", 1, null)
        )));
        ChecklistAiOrchestrator orchestrator = new ChecklistAiOrchestrator(aiClient, new ChecklistAiResponseValidator(), fallbackProvider, disabledAiProperties(), mock(ChecklistCatalogSelectionService.class));
        service = new ChecklistService(
                accessService,
                personalizationReader,
                orchestrator,
                checklistWriter,
                checklistRepository,
                checklistItemRepository,
                checklistAnswerRepository,
                fieldRecordCountRepository,
                generationProgressService,
                executionRecorder,
                aiGenerationDisplayService
        );
        lenient().when(session.getId()).thenReturn(100L);
    }

    @Test
    void 조회는_세션_회원_기본_양식_여부로_AI_생성_표시를_판정해_응답에_싣는다() {
        when(accessService.readStatus(7L, 1L, ErrorCode.CHECKLIST_ACCESS_DENIED))
                .thenReturn(new FieldVisitReadStatus(session, participant, false));
        when(participant.getStatus())
                .thenReturn(com.ssafy.ssabangpalbang.fieldvisit.domain.FieldParticipantStatus.IN_PROGRESS);
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.of(existingChecklist));
        when(existingChecklist.getId()).thenReturn(55L);
        when(existingChecklist.isFallback()).thenReturn(true);
        AiGenerationResponse display = new AiGenerationResponse(
                AiGenerationDisplayState.DEFAULT_FORM, AiCallDisclosure.CALLED);
        when(aiGenerationDisplayService.forChecklist(100L, 1L, true)).thenReturn(display);

        ChecklistDetailResponse response = service.getChecklist(7L, 1L);

        assertThat(response.checklist().aiGeneration()).isEqualTo(display);
        assertThat(response.checklist().isFallback()).isTrue();
        verify(aiGenerationDisplayService).forChecklist(100L, 1L, true);
    }

    @Test
    void 기존_체크리스트가_있으면_AI를_호출하지_않는다() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.of(existingChecklist));
        when(existingChecklist.getId()).thenReturn(55L);
        when(existingChecklist.getSessionId()).thenReturn(100L);
        when(existingChecklist.isFallback()).thenReturn(false);
        when(existingChecklist.getGeneratedAt()).thenReturn(java.time.Instant.parse("2026-07-25T05:03:00Z"));
        when(checklistItemRepository.findByChecklistIdOrderByDisplayOrderAsc(55L))
                .thenReturn(List.of());
        when(checklistAnswerRepository.findByChecklistItemIdIn(List.of()))
                .thenReturn(List.of());
        when(fieldRecordCountRepository.countByAuthorAndItemIds(eq(1L), any()))
                .thenReturn(Map.of());

        ChecklistService.GenerateResult result = service.generate(7L, 1L, ATTEMPT_ID);

        assertThat(result.httpStatus()).isEqualTo(HttpStatus.OK);
        assertThat(result.responseCode())
                .isEqualTo(ChecklistResponseCode.CHECKLIST_ALREADY_EXISTS);
        assertThat(aiClient.getLastRequest()).isNull();
        verify(checklistWriter, never()).save(anyLong(), anyLong(), any());
        verify(generationProgressService, never()).restart(100L, 1L, ATTEMPT_ID);
        verify(generationProgressService).advance(
                100L,
                1L,
                ATTEMPT_ID,
                ChecklistGenerationStage.COMPLETED
        );
    }

    @Test
    void UNIQUE_충돌_시_기존_결과를_반환한다() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existingChecklist));
        when(personalizationReader.read(1L, 7L))
                .thenReturn(new ChecklistPersonalizationResult(sampleInput(), false));
        when(checklistWriter.save(eq(100L), eq(1L), any()))
                .thenThrow(new DataIntegrityViolationException("unique"));
        when(existingChecklist.getId()).thenReturn(55L);
        when(existingChecklist.getSessionId()).thenReturn(100L);
        when(existingChecklist.isFallback()).thenReturn(false);
        when(existingChecklist.getGeneratedAt())
                .thenReturn(java.time.Instant.parse("2026-07-25T05:03:00Z"));
        when(checklistItemRepository.findByChecklistIdOrderByDisplayOrderAsc(55L))
                .thenReturn(List.of());
        when(checklistAnswerRepository.findByChecklistItemIdIn(List.of()))
                .thenReturn(List.of());
        when(fieldRecordCountRepository.countByAuthorAndItemIds(eq(1L), any()))
                .thenReturn(Map.of());

        ChecklistService.GenerateResult result = service.generate(7L, 1L, ATTEMPT_ID);

        assertThat(result.responseCode())
                .isEqualTo(ChecklistResponseCode.CHECKLIST_ALREADY_EXISTS);
        assertThat(result.httpStatus()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void 권한_실패는_전파한다() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenThrow(new BusinessException(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN));

        assertThatThrownBy(() -> service.generate(7L, 1L, ATTEMPT_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN);
    }

    @Test
    void generationProgressAdvancesWithSuccessfulBackendStages() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty());
        when(personalizationReader.read(1L, 7L))
                .thenReturn(new ChecklistPersonalizationResult(sampleInput(), false));
        when(checklistWriter.save(eq(100L), eq(1L), any()))
                .thenReturn(new ChecklistWriter.SavedChecklist(existingChecklist, List.of()));
        stubGeneratedChecklist(false);

        ChecklistService.GenerateResult result = service.generate(7L, 1L, ATTEMPT_ID);

        assertThat(result.responseCode())
                .isEqualTo(ChecklistResponseCode.CHECKLIST_GENERATE_SUCCESS);
        InOrder progress = inOrder(generationProgressService);
        progress.verify(generationProgressService).restart(100L, 1L, ATTEMPT_ID);
        progress.verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.PERSONALIZATION
        );
        progress.verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.AI_GENERATION
        );
        progress.verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.CONTENT_READY
        );
        progress.verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.RESULT_SAVING
        );
        progress.verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.COMPLETED
        );
    }

    @Test
    void fallbackProgressSkipsAiStageAndStillCompletes() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty());
        when(personalizationReader.read(1L, 7L))
                .thenReturn(new ChecklistPersonalizationResult(sampleInput(), true));
        when(checklistWriter.save(eq(100L), eq(1L), any()))
                .thenReturn(new ChecklistWriter.SavedChecklist(existingChecklist, List.of()));
        stubGeneratedChecklist(true);

        ChecklistService.GenerateResult result = service.generate(7L, 1L, ATTEMPT_ID);

        assertThat(result.responseCode())
                .isEqualTo(ChecklistResponseCode.CHECKLIST_FALLBACK_GENERATE_SUCCESS);
        verify(generationProgressService, never()).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.AI_GENERATION
        );
        verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.COMPLETED
        );
    }

    @Test
    void aiFailureFallbackKeepsAiStageAndCompletes() {
        aiClient = FakeChecklistAiClient.throwing(
                new ChecklistAiConnectionException("AI unavailable")
        );
        service = new ChecklistService(
                accessService,
                personalizationReader,
                new ChecklistAiOrchestrator(aiClient, new ChecklistAiResponseValidator(), fallbackProvider, disabledAiProperties(), mock(ChecklistCatalogSelectionService.class)),
                checklistWriter,
                checklistRepository,
                checklistItemRepository,
                checklistAnswerRepository,
                fieldRecordCountRepository,
                generationProgressService,
                executionRecorder,
                aiGenerationDisplayService
        );
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty());
        when(personalizationReader.read(1L, 7L))
                .thenReturn(new ChecklistPersonalizationResult(sampleInput(), false));
        when(checklistWriter.save(eq(100L), eq(1L), any()))
                .thenReturn(new ChecklistWriter.SavedChecklist(existingChecklist, List.of()));
        stubGeneratedChecklist(true);

        ChecklistService.GenerateResult result = service.generate(7L, 1L, ATTEMPT_ID);

        assertThat(result.responseCode())
                .isEqualTo(ChecklistResponseCode.CHECKLIST_FALLBACK_GENERATE_SUCCESS);
        verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.AI_GENERATION
        );
        verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.COMPLETED
        );
        verify(generationProgressService, never()).fail(100L, 1L, ATTEMPT_ID);
    }

    @Test
    void generationFailureIsRecordedWithoutReportingCompletion() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty());
        when(personalizationReader.read(1L, 7L))
                .thenThrow(new IllegalStateException("personalization failed"));

        assertThatThrownBy(() -> service.generate(7L, 1L, ATTEMPT_ID))
                .isInstanceOf(IllegalStateException.class);

        verify(generationProgressService).fail(100L, 1L, ATTEMPT_ID);
        verify(generationProgressService, never()).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.COMPLETED
        );
    }

    @Test
    void 기존_체크리스트_재사용은_시작_기록만_남긴다() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.of(existingChecklist));
        when(existingChecklist.getId()).thenReturn(55L);
        when(existingChecklist.getSessionId()).thenReturn(100L);
        when(existingChecklist.getGeneratedAt())
                .thenReturn(java.time.Instant.parse("2026-07-25T05:03:00Z"));
        when(checklistItemRepository.findByChecklistIdOrderByDisplayOrderAsc(55L))
                .thenReturn(List.of());
        when(checklistAnswerRepository.findByChecklistItemIdIn(List.of()))
                .thenReturn(List.of());
        when(fieldRecordCountRepository.countByAuthorAndItemIds(eq(1L), any()))
                .thenReturn(Map.of());

        service.generate(7L, 1L, ATTEMPT_ID);

        verify(executionRecorder).beginChecklist(7L, 100L, 1L, ATTEMPT_ID, true, true);
        verify(executionRecorder, never()).finishChecklist(any(), any(), anyBoolean(),
                anyBoolean(), anyLong());
        verify(executionRecorder, never()).failChecklist(any());
    }

    @Test
    void AI_결과를_저장하면_채택된_AI_호출로_기록한다() {
        stubNewChecklist(false);
        stubGeneratedChecklist(false);

        service.generate(7L, 1L, ATTEMPT_ID);

        GeneratedChecklistContent content = finishedContent(true, false);
        assertThat(content.aiCalled()).isTrue();
        assertThat(content.fallback()).isFalse();
    }

    @Test
    void 개인화_입력이_부족하면_AI를_호출하지_않은_폴백으로_기록한다() {
        stubNewChecklist(true);
        stubGeneratedChecklist(true);

        service.generate(7L, 1L, ATTEMPT_ID);

        GeneratedChecklistContent content = finishedContent(true, false);
        assertThat(content.aiCalled()).isFalse();
        assertThat(content.fallback()).isTrue();
        assertThat(content.fallbackTrail()).isNotEmpty();
    }

    @Test
    void AI_연결_실패_폴백은_AI_호출_사실과_사유를_기록한다() {
        aiClient = FakeChecklistAiClient.throwing(
                new ChecklistAiConnectionException("AI unavailable")
        );
        service = new ChecklistService(
                accessService,
                personalizationReader,
                new ChecklistAiOrchestrator(aiClient, new ChecklistAiResponseValidator(), fallbackProvider, disabledAiProperties(), mock(ChecklistCatalogSelectionService.class)),
                checklistWriter,
                checklistRepository,
                checklistItemRepository,
                checklistAnswerRepository,
                fieldRecordCountRepository,
                generationProgressService,
                executionRecorder,
                aiGenerationDisplayService
        );
        stubNewChecklist(false);
        stubGeneratedChecklist(true);

        service.generate(7L, 1L, ATTEMPT_ID);

        GeneratedChecklistContent content = finishedContent(true, false);
        assertThat(content.aiCalled()).isTrue();
        assertThat(content.fallbackReason()).isNotNull();
        assertThat(content.fallbackTier()).isEqualTo("HARDCODED");
    }

    @Test
    void UNIQUE_충돌은_채택되지_않은_동시_결과로_기록한다() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existingChecklist));
        when(personalizationReader.read(1L, 7L))
                .thenReturn(new ChecklistPersonalizationResult(sampleInput(), false));
        when(checklistWriter.save(eq(100L), eq(1L), any()))
                .thenThrow(new DataIntegrityViolationException("unique"));
        when(executionRecorder.beginChecklist(7L, 100L, 1L, ATTEMPT_ID, true, false))
                .thenReturn(START);
        when(existingChecklist.getId()).thenReturn(55L);
        when(existingChecklist.getSessionId()).thenReturn(100L);
        when(existingChecklist.getGeneratedAt())
                .thenReturn(java.time.Instant.parse("2026-07-25T05:03:00Z"));
        when(checklistItemRepository.findByChecklistIdOrderByDisplayOrderAsc(55L))
                .thenReturn(List.of());
        when(checklistAnswerRepository.findByChecklistItemIdIn(List.of()))
                .thenReturn(List.of());
        when(fieldRecordCountRepository.countByAuthorAndItemIds(eq(1L), any()))
                .thenReturn(Map.of());

        service.generate(7L, 1L, ATTEMPT_ID);

        finishedContent(false, true);
    }

    @Test
    void 생성_실패는_시작한_기록을_실패로_닫는다() {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty());
        when(executionRecorder.beginChecklist(7L, 100L, 1L, ATTEMPT_ID, true, false))
                .thenReturn(START);
        when(personalizationReader.read(1L, 7L))
                .thenThrow(new IllegalStateException("personalization failed"));

        assertThatThrownBy(() -> service.generate(7L, 1L, ATTEMPT_ID))
                .isInstanceOf(IllegalStateException.class);

        verify(executionRecorder).failChecklist(START);
    }

    @Test
    void 기록_저장소가_실패해도_생성_응답은_같다() {
        AiExecutionWriter brokenWriter = mock(AiExecutionWriter.class);
        when(brokenWriter.beginChecklist(anyLong(), anyLong(), anyLong(), anyString(),
                anyBoolean(), anyBoolean(), anyString()))
                .thenReturn(START);
        doThrow(new IllegalStateException("history down")).when(brokenWriter)
                .finishChecklist(any(), any(), anyBoolean(), anyBoolean(), anyLong());
        service = new ChecklistService(
                accessService,
                personalizationReader,
                new ChecklistAiOrchestrator(aiClient, new ChecklistAiResponseValidator(), fallbackProvider, disabledAiProperties(), mock(ChecklistCatalogSelectionService.class)),
                checklistWriter,
                checklistRepository,
                checklistItemRepository,
                checklistAnswerRepository,
                fieldRecordCountRepository,
                generationProgressService,
                new AiExecutionRecorder(brokenWriter, new AiExecutionSavepoint(
                        mock(DataSource.class), mock(PlatformTransactionManager.class))),
                aiGenerationDisplayService
        );
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty());
        when(personalizationReader.read(1L, 7L))
                .thenReturn(new ChecklistPersonalizationResult(sampleInput(), false));
        when(checklistWriter.save(eq(100L), eq(1L), any()))
                .thenReturn(new ChecklistWriter.SavedChecklist(existingChecklist, List.of()));
        stubGeneratedChecklist(false);

        ChecklistService.GenerateResult result = service.generate(7L, 1L, ATTEMPT_ID);

        assertThat(result.httpStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.responseCode())
                .isEqualTo(ChecklistResponseCode.CHECKLIST_GENERATE_SUCCESS);
        verify(generationProgressService).advance(
                100L, 1L, ATTEMPT_ID, ChecklistGenerationStage.COMPLETED
        );
    }

    private void stubNewChecklist(boolean insufficientPersonalization) {
        when(accessService.requireChecklistGenerationParticipation(
                eq(7L), eq(1L), eq(ErrorCode.CHECKLIST_GENERATE_FORBIDDEN)
        )).thenReturn(new FieldVisitParticipation(session, participant));
        when(checklistRepository.findBySessionIdAndMemberId(100L, 1L))
                .thenReturn(Optional.empty());
        when(personalizationReader.read(1L, 7L))
                .thenReturn(new ChecklistPersonalizationResult(
                        sampleInput(), insufficientPersonalization));
        when(checklistWriter.save(eq(100L), eq(1L), any()))
                .thenReturn(new ChecklistWriter.SavedChecklist(existingChecklist, List.of()));
        when(executionRecorder.beginChecklist(7L, 100L, 1L, ATTEMPT_ID, true, false))
                .thenReturn(START);
    }

    private GeneratedChecklistContent finishedContent(boolean adopted, boolean concurrent) {
        ArgumentCaptor<GeneratedChecklistContent> content =
                ArgumentCaptor.forClass(GeneratedChecklistContent.class);
        verify(executionRecorder).finishChecklist(eq(START), content.capture(), eq(adopted),
                eq(concurrent), anyLong());
        verify(executionRecorder, never()).failChecklist(any());
        return content.getValue();
    }

    private void stubGeneratedChecklist(boolean fallback) {
        when(existingChecklist.getId()).thenReturn(55L);
        when(existingChecklist.getSessionId()).thenReturn(100L);
        when(existingChecklist.isFallback()).thenReturn(fallback);
        when(existingChecklist.getGeneratedAt())
                .thenReturn(java.time.Instant.parse("2026-07-25T05:03:00Z"));
        when(checklistAnswerRepository.findByChecklistItemIdIn(List.of()))
                .thenReturn(List.of());
        when(fieldRecordCountRepository.countByAuthorAndItemIds(eq(1L), any()))
                .thenReturn(Map.of());
    }

    private static FieldVisitAiProperties disabledAiProperties() {
        FieldVisitAiProperties properties = new FieldVisitAiProperties();
        properties.setCatalogSelectionEnabled(false);
        return properties;
    }

    private ChecklistPersonalizationInput sampleInput() {
        return new ChecklistPersonalizationInput(
                new ChecklistPersonalizationInput.MemberOnboardingSection(
                        "RESIDENCE", "SINGLE", true, false,
                        List.of("TRANSPORT"), "THIRTIES"
                ),
                new ChecklistPersonalizationInput.ApartmentSection(
                        1L, "단지", "서울", "강남", "역삼", 100, "2010", 50
                ),
                new ChecklistPersonalizationInput.StudySection(7L, "RESIDENCE", "goal")
        );
    }
}
