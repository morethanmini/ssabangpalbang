package com.ssafy.ssabangpalbang.batch.web;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.batch.config.BatchInternalSecurityConfiguration;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.PipelineResult;
import com.ssafy.ssabangpalbang.batch.run.PipelineTrigger;
import com.ssafy.ssabangpalbang.batch.run.RunResult;
import com.ssafy.ssabangpalbang.batch.run.RunStatus;
import com.ssafy.ssabangpalbang.batch.status.IngestStatusQueryService;
import com.ssafy.ssabangpalbang.batch.status.IngestStatusResponse;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-163 내부 배치 API: 내부 Token 인증(401), 실행 결과 → HTTP 상태(202/409/404/400), 상태 조회.
 * 실행기·조회 서비스는 mock이다. Token 값은 테스트 전용 가짜 값이다.
 */
@WebMvcTest(BatchInternalController.class)
@Import({
        BatchInternalSecurityConfiguration.class,
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = "batch.internal-token=batch-test-token")
class BatchInternalControllerTest {

    private static final String PIPELINES = "/internal/v1/batch/pipelines";
    private static final String RESTART = "/internal/v1/batch/jobs/{jobName}/restart";
    private static final String STATUS = "/internal/v1/batch/status";
    private static final String VALID_TOKEN = "Bearer batch-test-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IngestJobRunner jobRunner;

    @MockitoBean
    private IngestStatusQueryService statusQueryService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void Authorization이_없으면_401이고_실행하지_않는다() throws Exception {
        mockMvc.perform(pipelineRequest("202609", "202609"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("BATCH_INTERNAL_AUTHENTICATION_FAILED"))
                .andExpect(jsonPath("$.data").value(Matchers.nullValue()));

        verifyNoInteractions(jobRunner, statusQueryService, jwtTokenProvider);
    }

    @Test
    void 틀린_Token_Basic_형식_회원_Access_Token은_모두_401이다() throws Exception {
        for (String authorization : List.of(
                "Bearer wrong-token",
                "Basic batch-test-token",
                "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2lnbmF0dXJl",
                "Bearer "
        )) {
            mockMvc.perform(pipelineRequest("202609", "202609").header(HttpHeaders.AUTHORIZATION, authorization))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("BATCH_INTERNAL_AUTHENTICATION_FAILED"));
        }
        mockMvc.perform(get(STATUS).header(HttpHeaders.AUTHORIZATION, "Bearer wrong-token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(RESTART, "transactionSyncJob")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"runKey\":\"20261022_001\"}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(jobRunner, statusQueryService, jwtTokenProvider);
    }

    @Test
    void 파이프라인을_시작하면_202와_runKey를_돌려준다() throws Exception {
        when(jobRunner.startPipeline("202107", "202610", PipelineTrigger.MANUAL))
                .thenReturn(new PipelineResult(RunStatus.STARTED, "20261022_001", 11L, "started"));

        mockMvc.perform(pipelineRequest("202107", "202610").header(HttpHeaders.AUTHORIZATION, VALID_TOKEN))
                .andExpect(status().isAccepted())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("BATCH_PIPELINE_STARTED"))
                .andExpect(jsonPath("$.data.runKey").value("20261022_001"))
                .andExpect(jsonPath("$.data.status").value("STARTED"))
                .andExpect(jsonPath("$.data.jobExecutionId").value(11));

        verify(jobRunner).startPipeline("202107", "202610", PipelineTrigger.MANUAL);
        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 실행_중이면_409_ALREADY_RUNNING이다() throws Exception {
        when(jobRunner.startPipeline(anyString(), anyString(), any()))
                .thenReturn(new PipelineResult(RunStatus.ALREADY_RUNNING, null, 7L, "적재 Job이 실행 중입니다"));

        mockMvc.perform(pipelineRequest("202609", "202609").header(HttpHeaders.AUTHORIZATION, VALID_TOKEN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("BATCH_JOB_ALREADY_RUNNING"))
                .andExpect(jsonPath("$.data.status").value("ALREADY_RUNNING"))
                .andExpect(jsonPath("$.data.jobExecutionId").value(7))
                .andExpect(jsonPath("$.data.runKey").doesNotExist());
    }

    @Test
    void 기간_형식이_틀리면_400이고_실행기를_부르지_않는다() throws Exception {
        for (String[] period : List.of(
                new String[]{"202613", "202610"},
                new String[]{"2026-09", "202610"},
                new String[]{"", "202610"}
        )) {
            mockMvc.perform(pipelineRequest(period[0], period[1]).header(HttpHeaders.AUTHORIZATION, VALID_TOKEN))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post(PIPELINES)
                        .header(HttpHeaders.AUTHORIZATION, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromYm\":\"202609\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(jobRunner);
    }

    @Test
    void 실행기가_기간을_거절하면_400_BATCH_RUN_INVALID다() throws Exception {
        when(jobRunner.startPipeline("202610", "202609", PipelineTrigger.MANUAL))
                .thenReturn(new PipelineResult(RunStatus.INVALID, null, null, "fromYm은 toYm보다 늦을 수 없습니다."));

        mockMvc.perform(pipelineRequest("202610", "202609").header(HttpHeaders.AUTHORIZATION, VALID_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BATCH_RUN_INVALID"))
                .andExpect(jsonPath("$.data.status").value("INVALID"));
    }

    @Test
    void 재시작_결과를_HTTP_상태로_바꾼다() throws Exception {
        String runKey = "20261022_001";
        Map<RunStatus, Integer> expected = Map.of(
                RunStatus.STARTED, 202,
                RunStatus.ALREADY_RUNNING, 409,
                RunStatus.ALREADY_COMPLETED, 409,
                RunStatus.NOT_FOUND, 404,
                RunStatus.INVALID, 400
        );
        for (Map.Entry<RunStatus, Integer> entry : expected.entrySet()) {
            when(jobRunner.restart("transactionSyncJob", runKey))
                    .thenReturn(new RunResult(entry.getKey(), entry.getKey() == RunStatus.NOT_FOUND ? null : 5L, "m"));

            mockMvc.perform(post(RESTART, "transactionSyncJob")
                            .header(HttpHeaders.AUTHORIZATION, VALID_TOKEN)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"runKey\":\"" + runKey + "\"}"))
                    .andExpect(status().is(entry.getValue()))
                    .andExpect(jsonPath("$.data.status").value(entry.getKey().name()))
                    .andExpect(jsonPath("$.data.jobName").value("transactionSyncJob"))
                    .andExpect(jsonPath("$.data.runKey").value(runKey));
        }
    }

    @Test
    void 재시작_runKey_형식이_틀리면_400이다() throws Exception {
        mockMvc.perform(post(RESTART, "transactionSyncJob")
                        .header(HttpHeaders.AUTHORIZATION, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"runKey\":\"latest\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(jobRunner);
    }

    @Test
    void 상태를_조회한다() throws Exception {
        when(statusQueryService.getStatus("11680")).thenReturn(new IngestStatusResponse(
                LocalDate.of(2026, 10, 20),
                "202107",
                "202610",
                List.of(new IngestStatusResponse.LawdMonthSuccess(
                        "11680", "202610", OffsetDateTime.parse("2026-10-22T04:20:00+09:00"))),
                new IngestStatusResponse.LatestRun(
                        "20261022_001", "COMPLETED", "FAILED", 1,
                        OffsetDateTime.parse("2026-10-22T04:00:00+09:00"),
                        OffsetDateTime.parse("2026-10-22T04:40:00+09:00")),
                Map.of("APARTMENT_NOT_FOUND", 12L)
        ));

        mockMvc.perform(get(STATUS).param("lawdCode", "11680").header(HttpHeaders.AUTHORIZATION, VALID_TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("BATCH_STATUS_SUCCESS"))
                .andExpect(jsonPath("$.data.latestDealDate").value("2026-10-20"))
                .andExpect(jsonPath("$.data.coveredFromYm").value("202107"))
                .andExpect(jsonPath("$.data.coveredToYm").value("202610"))
                .andExpect(jsonPath("$.data.lastSuccessByLawdMonth[0].lawdCode").value("11680"))
                .andExpect(jsonPath("$.data.lastSuccessByLawdMonth[0].finishedAt")
                        .value("2026-10-22T04:20:00+09:00"))
                .andExpect(jsonPath("$.data.latestRun.runKey").value("20261022_001"))
                .andExpect(jsonPath("$.data.latestRun.transactionStatus").value("FAILED"))
                .andExpect(jsonPath("$.data.latestRun.failedPartitions").value(1))
                .andExpect(jsonPath("$.data.pendingGaps.APARTMENT_NOT_FOUND").value(12));
    }

    @Test
    void 상태_조회_lawdCode_형식이_틀리면_400이다() throws Exception {
        mockMvc.perform(get(STATUS).param("lawdCode", "1168").header(HttpHeaders.AUTHORIZATION, VALID_TOKEN))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(statusQueryService);
    }

    private MockHttpServletRequestBuilder pipelineRequest(String fromYm, String toYm) {
        return post(PIPELINES)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromYm\":\"" + fromYm + "\",\"toYm\":\"" + toYm + "\"}");
    }
}
