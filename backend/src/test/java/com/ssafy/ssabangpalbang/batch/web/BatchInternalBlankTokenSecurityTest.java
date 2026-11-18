package com.ssafy.ssabangpalbang.batch.web;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.batch.config.BatchInternalSecurityConfiguration;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.status.IngestStatusQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-163: {@code BATCH_INTERNAL_TOKEN}이 비어 있으면 앱은 기동하고(컨텍스트 로드) 내부 배치 API는 모든 요청을 401로
 * 거절한다. {@link BatchInternalControllerTest}의 인증 검증을 Token 미설정 설정으로 나눈 것이다.
 */
@WebMvcTest(BatchInternalController.class)
@Import({
        BatchInternalSecurityConfiguration.class,
        AuthSecurityConfiguration.class
})
@TestPropertySource(properties = "batch.internal-token=")
class BatchInternalBlankTokenSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IngestJobRunner jobRunner;

    @MockitoBean
    private IngestStatusQueryService statusQueryService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void 설정_Token이_비어_있으면_어떤_Bearer도_401이다() throws Exception {
        for (String authorization : List.of("Bearer batch-test-token", "Bearer anything", "Bearer ")) {
            mockMvc.perform(post("/internal/v1/batch/pipelines")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fromYm\":\"202609\",\"toYm\":\"202609\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("BATCH_INTERNAL_AUTHENTICATION_FAILED"));
            mockMvc.perform(get("/internal/v1/batch/status").header(HttpHeaders.AUTHORIZATION, authorization))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(post("/internal/v1/batch/jobs/{jobName}/restart", "transactionSyncJob")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"runKey\":\"20261022_001\"}"))
                    .andExpect(status().isUnauthorized());
        }

        verifyNoInteractions(jobRunner, statusQueryService, jwtTokenProvider);
    }
}
