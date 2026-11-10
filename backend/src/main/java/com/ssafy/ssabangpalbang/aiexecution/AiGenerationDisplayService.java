package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Run;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.Set;

/**
 * 리포트·체크리스트 응답에 붙일 AI 생성 표시 상태를 실행 기록에서 만든다(AI-014 2단계).
 *
 * <ul>
 *   <li>판정 규칙은 {@link AiGenerationDisplay}(1단계)를 그대로 쓴다.</li>
 *   <li>업무 데이터와 기록이 어긋나면(리포트 상태와 Run 상태, 체크리스트 기본 양식 여부와 Run 판정)
 *       추측하지 않고 UNKNOWN이다.</li>
 *   <li>기록 조회가 실패해도 상세 조회는 막지 않고 UNKNOWN이다. 호출 쪽 트랜잭션을 롤백 전용으로
 *       만들지 않도록 조회 메서드는 트랜잭션 프록시를 거치지 않는다.</li>
 * </ul>
 *
 * <p><b>호출 전제:</b> PostgreSQL은 문장 하나가 실패하면 그 트랜잭션의 이후 문장을 모두 거부한다.
 * 그래서 이 서비스는 <b>호출 쪽 트랜잭션의 마지막 DB 접근</b>으로 불러야 한다(이 호출 뒤에 같은
 * 트랜잭션에서 다른 조회·저장을 하지 않는다). 현재 호출부: {@code ReportDetailService.getDetail},
 * {@code ChecklistService.getChecklist}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiGenerationDisplayService {

    private static final Set<String> OPEN_RUN = Set.of("PENDING", "IN_PROGRESS");

    private final AiExecutionQueryService queryService;

    /**
     * @param reportStatus 리포트 상태 이름(PENDING / IN_PROGRESS / DONE / FAILED)
     */
    public AiGenerationResponse forReport(long reportId, String reportStatus) {
        try {
            Optional<Run> found = queryService.findLatestReportRun(reportId);
            if (found.isEmpty() || !matchesReport(reportStatus, found.get().status())) {
                return AiGenerationResponse.unknown();
            }
            Run run = withReportGeneration(found.get(), reportId);
            return AiGenerationResponse.from(AiGenerationDisplay.of(run));
        } catch (RuntimeException exception) {
            log.warn("AI generation display unavailable. feature=REPORT type={}",
                    exception.getClass().getSimpleName());
            return AiGenerationResponse.unknown();
        }
    }

    /**
     * @param checklistFallback 저장된 체크리스트의 기본 양식 여부({@code checklist.is_fallback})
     */
    public AiGenerationResponse forChecklist(long sessionId, long memberId, boolean checklistFallback) {
        try {
            Optional<Run> found = queryService.findChecklistResultRun(sessionId, memberId);
            if (found.isEmpty()) {
                return AiGenerationResponse.unknown();
            }
            AiGenerationDisplay.Result result = AiGenerationDisplay.of(found.get());
            if (contradictsChecklist(result.state(), checklistFallback)) {
                // 이 Run이 지금 체크리스트를 만든 것인지 확신할 수 없다(재생성 등).
                return AiGenerationResponse.unknown();
            }
            return AiGenerationResponse.from(result);
        } catch (RuntimeException exception) {
            log.warn("AI generation display unavailable. feature=CHECKLIST type={}",
                    exception.getClass().getSimpleName());
            return AiGenerationResponse.unknown();
        }
    }

    private static boolean matchesReport(String reportStatus, String runStatus) {
        if (reportStatus == null || runStatus == null) {
            return false;
        }
        return switch (reportStatus) {
            case "DONE" -> "SUCCEEDED".equals(runStatus);
            case "FAILED" -> "FAILED".equals(runStatus);
            case "PENDING", "IN_PROGRESS" -> OPEN_RUN.contains(runStatus);
            default -> false;
        };
    }

    /**
     * 생성 방식 기록 전(AI-014 2단계 배포 전)에 끝난 Run은 호출·채택·tier가 비어 있다.
     * 완료 때 Worker가 보낸 {@code report.generation_json.mode}가 있으면 같은 매핑으로 채우고,
     * 그것도 없으면(구버전 Worker) 그대로 두어 UNKNOWN이 된다.
     */
    private Run withReportGeneration(Run run, long reportId) {
        if (!"SUCCEEDED".equals(run.status()) || run.reuseType() != null
                || run.fallbackTier() != null) {
            return run;
        }
        ReportGenerationOutcome outcome = ReportGenerationOutcome.of(
                queryService.findReportGenerationMode(reportId).orElse(null));
        if (outcome == null) {
            return run;
        }
        return new Run(run.id(), run.runKey(), run.featureType(), run.triggerType(),
                run.studyId(), run.fieldSessionId(), run.memberId(), run.reportId(),
                run.status(), run.reuseType(), outcome.aiCalled(), outcome.resultAdopted(),
                outcome.fallbackTier(), run.firstReasonCode(), run.finalReasonCode(),
                run.attemptCount(), run.requestedAt(), run.startedAt(), run.finishedAt(),
                run.recordState());
    }

    private static boolean contradictsChecklist(AiGenerationDisplayState state, boolean fallback) {
        return (state == AiGenerationDisplayState.AI_GENERATED && fallback)
                || (state == AiGenerationDisplayState.DEFAULT_FORM && !fallback);
    }
}
