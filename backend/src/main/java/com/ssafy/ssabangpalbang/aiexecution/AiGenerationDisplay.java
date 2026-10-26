package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.RecordState;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Run;

import java.util.Set;

/**
 * 실행 기록(Run)을 사용자 표시 상태로 판정한다(AI-014 1단계). 순수 함수이며 저장·조회를 하지 않는다.
 * 기록에 근거가 없거나 서로 모순되면 추측하지 않고 {@link AiGenerationDisplayState#UNKNOWN}으로 둔다.
 *
 * <p>규칙은 docs/contracts/ai-generation-display-state-DRAFT.md와 같다(초안, 팀 합의 전).
 */
public final class AiGenerationDisplay {

    private static final Set<String> REUSE_TYPES = Set.of("EXISTING_RESULT", "CONCURRENT_RESULT");
    private static final Set<String> DEFAULT_TIERS = Set.of("CATALOG", "HARDCODED", "DETERMINISTIC");

    private AiGenerationDisplay() {
    }

    /** 판정 결과. disclosure는 상태와 별개로 AI 호출 여부를 알려 준다. */
    public record Result(AiGenerationDisplayState state, AiCallDisclosure disclosure) {
    }

    /** Run이 없으면(기록 없음) 이력 확인 불가다. */
    public static Result of(Run run) {
        if (run == null) {
            return new Result(AiGenerationDisplayState.UNKNOWN, AiCallDisclosure.UNKNOWN);
        }
        return of(run.status(), run.recordState(), run.reuseType(), run.aiCalled(),
                run.resultAdopted(), run.fallbackTier());
    }

    public static Result of(
            String status, RecordState recordState, String reuseType,
            Boolean aiCalled, Boolean resultAdopted, String fallbackTier
    ) {
        if (status == null || recordState == null || recordState == RecordState.INCOMPLETE) {
            // 기록이 끊겼을 수 있어 호출 여부도 단정하지 않는다.
            return new Result(AiGenerationDisplayState.UNKNOWN, AiCallDisclosure.UNKNOWN);
        }
        switch (status) {
            case "PENDING", "IN_PROGRESS":
                return new Result(AiGenerationDisplayState.IN_PROGRESS, disclosure(aiCalled));
            case "FAILED":
                return new Result(AiGenerationDisplayState.FAILED, disclosure(aiCalled));
            case "SUCCEEDED":
                break;
            default:
                return unknown(aiCalled);
        }
        if (reuseType != null) {
            // 재사용된 결과의 원래 생성 방식은 이 Run에 없다. 호출 여부를 단정하지 않는다.
            return REUSE_TYPES.contains(reuseType)
                    ? new Result(AiGenerationDisplayState.REUSED, AiCallDisclosure.UNKNOWN)
                    : unknown(aiCalled);
        }
        if ("NONE".equals(fallbackTier) && Boolean.TRUE.equals(resultAdopted)) {
            return new Result(AiGenerationDisplayState.AI_GENERATED, disclosure(aiCalled));
        }
        if (fallbackTier != null && DEFAULT_TIERS.contains(fallbackTier)) {
            return new Result(AiGenerationDisplayState.DEFAULT_FORM, disclosure(aiCalled));
        }
        return unknown(aiCalled);
    }

    private static Result unknown(Boolean aiCalled) {
        return new Result(AiGenerationDisplayState.UNKNOWN, disclosure(aiCalled));
    }

    private static AiCallDisclosure disclosure(Boolean aiCalled) {
        if (aiCalled == null) {
            return AiCallDisclosure.UNKNOWN;
        }
        return aiCalled ? AiCallDisclosure.CALLED : AiCallDisclosure.NOT_CALLED;
    }
}
