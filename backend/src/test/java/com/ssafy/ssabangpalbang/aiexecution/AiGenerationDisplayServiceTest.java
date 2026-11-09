package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.RecordState;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Run;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Instant;
import java.util.Optional;

import static com.ssafy.ssabangpalbang.aiexecution.AiCallDisclosure.CALLED;
import static com.ssafy.ssabangpalbang.aiexecution.AiCallDisclosure.NOT_CALLED;
import static com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState.AI_GENERATED;
import static com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState.DEFAULT_FORM;
import static com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState.FAILED;
import static com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState.IN_PROGRESS;
import static com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplayState.REUSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiGenerationDisplayServiceTest {

    private static final long REPORT_ID = 48L;
    private static final long SESSION_ID = 88L;
    private static final long MEMBER_ID = 7L;

    @Mock AiExecutionQueryService queryService;
    @InjectMocks AiGenerationDisplayService service;

    @Test
    void 리포트_LLM_완료는_AI로_생성됨이고_AI를_호출했다() {
        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "SUCCEEDED", null, true, true, "NONE")));

        assertThat(service.forReport(REPORT_ID, "DONE"))
                .isEqualTo(new AiGenerationResponse(AI_GENERATED, CALLED));
        verify(queryService, never()).findReportGenerationMode(REPORT_ID);
    }

    @Test
    void 리포트_고정_결과는_기본_양식이고_AI를_호출하지_않았다() {
        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "SUCCEEDED", null, false, false,
                        "DETERMINISTIC")));

        assertThat(service.forReport(REPORT_ID, "DONE"))
                .isEqualTo(new AiGenerationResponse(DEFAULT_FORM, NOT_CALLED));
    }

    @Test
    void 기록_보강_전에_끝난_리포트는_Worker가_남긴_생성_방식으로_판정한다() {
        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "SUCCEEDED", null, null, null, null)));
        when(queryService.findReportGenerationMode(REPORT_ID)).thenReturn(Optional.of("LLM"));

        assertThat(service.forReport(REPORT_ID, "DONE"))
                .isEqualTo(new AiGenerationResponse(AI_GENERATED, CALLED));
    }

    @Test
    void 생성_방식_기록도_없는_과거_리포트는_이력_확인_불가다() {
        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "SUCCEEDED", null, null, null, null)));
        when(queryService.findReportGenerationMode(REPORT_ID)).thenReturn(Optional.empty());

        assertThat(service.forReport(REPORT_ID, "DONE")).isEqualTo(AiGenerationResponse.unknown());
    }

    @Test
    void 리포트_실패와_생성_중은_실행_기록과_상태가_맞을_때만_보여_준다() {
        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "FAILED", null, null, null, null)));
        assertThat(service.forReport(REPORT_ID, "FAILED").state()).isEqualTo(FAILED);

        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "IN_PROGRESS", null, null, null, null)));
        assertThat(service.forReport(REPORT_ID, "IN_PROGRESS").state()).isEqualTo(IN_PROGRESS);
    }

    @Test
    void 리포트_상태와_실행_기록이_어긋나면_이력_확인_불가다() {
        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "IN_PROGRESS", null, null, null, null)));
        assertThat(service.forReport(REPORT_ID, "DONE")).isEqualTo(AiGenerationResponse.unknown());

        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "SUCCEEDED", null, true, true, "NONE")));
        assertThat(service.forReport(REPORT_ID, "FAILED")).isEqualTo(AiGenerationResponse.unknown());
    }

    @Test
    void 리포트_실행_기록이_없거나_조회에_실패하면_이력_확인_불가다() {
        when(queryService.findLatestReportRun(REPORT_ID)).thenReturn(Optional.empty());
        assertThat(service.forReport(REPORT_ID, "DONE")).isEqualTo(AiGenerationResponse.unknown());

        when(queryService.findLatestReportRun(REPORT_ID))
                .thenThrow(new DataAccessResourceFailureException("down"));
        assertThat(service.forReport(REPORT_ID, "DONE")).isEqualTo(AiGenerationResponse.unknown());
    }

    @Test
    void 체크리스트_AI_결과는_AI로_생성됨이다() {
        when(queryService.findChecklistResultRun(SESSION_ID, MEMBER_ID))
                .thenReturn(Optional.of(run("CHECKLIST", "SUCCEEDED", null, true, true, "NONE")));

        assertThat(service.forChecklist(SESSION_ID, MEMBER_ID, false))
                .isEqualTo(new AiGenerationResponse(AI_GENERATED, CALLED));
    }

    @Test
    void AI를_호출한_뒤_기본_양식으로_바뀐_체크리스트는_미호출로_표시하지_않는다() {
        when(queryService.findChecklistResultRun(SESSION_ID, MEMBER_ID))
                .thenReturn(Optional.of(run("CHECKLIST", "SUCCEEDED", null, true, true,
                        "CATALOG")));

        assertThat(service.forChecklist(SESSION_ID, MEMBER_ID, true))
                .isEqualTo(new AiGenerationResponse(DEFAULT_FORM, CALLED));
    }

    @Test
    void 개인화_입력_부족_기본_양식은_AI를_호출하지_않았다() {
        when(queryService.findChecklistResultRun(SESSION_ID, MEMBER_ID))
                .thenReturn(Optional.of(run("CHECKLIST", "SUCCEEDED", null, false, true,
                        "DETERMINISTIC")));

        assertThat(service.forChecklist(SESSION_ID, MEMBER_ID, true))
                .isEqualTo(new AiGenerationResponse(DEFAULT_FORM, NOT_CALLED));
    }

    @Test
    void 체크리스트_기본_양식_여부와_실행_기록이_어긋나면_이력_확인_불가다() {
        when(queryService.findChecklistResultRun(SESSION_ID, MEMBER_ID))
                .thenReturn(Optional.of(run("CHECKLIST", "SUCCEEDED", null, true, true, "NONE")));
        assertThat(service.forChecklist(SESSION_ID, MEMBER_ID, true))
                .isEqualTo(AiGenerationResponse.unknown());

        when(queryService.findChecklistResultRun(SESSION_ID, MEMBER_ID))
                .thenReturn(Optional.of(run("CHECKLIST", "SUCCEEDED", null, false, true,
                        "HARDCODED")));
        assertThat(service.forChecklist(SESSION_ID, MEMBER_ID, false))
                .isEqualTo(AiGenerationResponse.unknown());
    }

    @Test
    void 체크리스트를_만든_실행_기록이_없거나_조회에_실패하면_이력_확인_불가다() {
        when(queryService.findChecklistResultRun(SESSION_ID, MEMBER_ID))
                .thenReturn(Optional.empty());
        assertThat(service.forChecklist(SESSION_ID, MEMBER_ID, false))
                .isEqualTo(AiGenerationResponse.unknown());

        when(queryService.findChecklistResultRun(SESSION_ID, MEMBER_ID))
                .thenThrow(new DataAccessResourceFailureException("down"));
        assertThat(service.forChecklist(SESSION_ID, MEMBER_ID, false))
                .isEqualTo(AiGenerationResponse.unknown());
    }

    @Test
    void 재사용_기록은_재사용으로_보여_주고_호출_여부를_단정하지_않는다() {
        when(queryService.findLatestReportRun(REPORT_ID))
                .thenReturn(Optional.of(run("REPORT", "SUCCEEDED", "EXISTING_RESULT", null, false,
                        null)));

        assertThat(service.forReport(REPORT_ID, "DONE"))
                .isEqualTo(new AiGenerationResponse(REUSED, AiCallDisclosure.UNKNOWN));
        verify(queryService, never()).findReportGenerationMode(REPORT_ID);
    }

    private static Run run(String feature, String status, String reuseType, Boolean aiCalled,
                           Boolean adopted, String tier) {
        RecordState recordState = "SUCCEEDED".equals(status) || "FAILED".equals(status)
                ? RecordState.COMPLETE : RecordState.IN_PROGRESS;
        return new Run(1L, feature + ":key", feature, "USER_REQUEST", 1L, SESSION_ID,
                MEMBER_ID, "REPORT".equals(feature) ? REPORT_ID : null, status, reuseType,
                aiCalled, adopted, tier, null, null, 1, Instant.EPOCH, Instant.EPOCH, null,
                recordState);
    }
}
