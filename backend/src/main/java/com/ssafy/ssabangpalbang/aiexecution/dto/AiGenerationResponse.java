package com.ssafy.ssabangpalbang.aiexecution.dto;

import com.ssafy.ssabangpalbang.aiexecution.AiCallDisclosure;
import com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplay;
import com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 사용자에게 보여 줄 AI 생성 표시 상태(AI-014). 실행 기록이 보장하는 사실만 담는다.
 * 모델·프롬프트·비용·사유 코드는 넣지 않는다.
 */
@Schema(name = "AiGeneration", description = "AI 생성 표시 상태(AI-014). 성공 상태는 품질·사실을 보증하지 않는다")
public record AiGenerationResponse(
        @Schema(description = "AI_GENERATED(AI로 생성) / DEFAULT_FORM(기본 양식) / FAILED(생성 실패) / "
                + "IN_PROGRESS(생성 중) / UNKNOWN(이력 확인 불가). REUSED는 리포트 상세·체크리스트 조회·"
                + "챗봇 대화 이력에서는 나오지 않는다(리포트·체크리스트는 처음 만든 실행의 상태, "
                + "챗봇은 메시지마다 새로 생성)",
                example = "AI_GENERATED")
        AiGenerationDisplayState state,
        @Schema(description = "AI 호출 여부. CALLED / NOT_CALLED / UNKNOWN. "
                + "DEFAULT_FORM이어도 CALLED면 AI를 호출한 뒤 결과를 쓰지 않은 것이라 '미호출'로 표시하지 않는다",
                example = "CALLED")
        AiCallDisclosure aiCall
) {

    public static AiGenerationResponse unknown() {
        return new AiGenerationResponse(AiGenerationDisplayState.UNKNOWN, AiCallDisclosure.UNKNOWN);
    }

    public static AiGenerationResponse from(AiGenerationDisplay.Result result) {
        return new AiGenerationResponse(result.state(), result.disclosure());
    }
}
