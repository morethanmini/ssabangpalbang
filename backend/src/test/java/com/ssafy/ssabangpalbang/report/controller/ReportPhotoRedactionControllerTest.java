package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoRedactionRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.service.ReportPhotoRedactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReportPhotoRedactionController.class)
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
class ReportPhotoRedactionControllerTest {

    private static final String REDACT = "/api/v1/reports/5/publication/photos/9/redactions";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportPhotoRedactionService service;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void login() {
        when(jwtTokenProvider.parseAccessToken("tok")).thenReturn(7L);
    }

    @Test
    void 로그인하지_않으면_비교_조회와_가림_요청이_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/reports/5/publication/photos/9/review")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(REDACT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseDerivativeId\":11,\"boxes\":[]}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void 기준_사본_ID나_영역_목록이_없으면_400이다() throws Exception {
        mockMvc.perform(post(REDACT).header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"boxes\":[]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(REDACT).header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"baseDerivativeId\":11}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 영역이_21개_이상이거나_크기가_0이면_400이다() throws Exception {
        String many = IntStream.range(0, 21)
                .mapToObj(i -> "{\"x\":0,\"y\":0,\"width\":1,\"height\":1}")
                .collect(Collectors.joining(",", "[", "]"));
        mockMvc.perform(post(REDACT).header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseDerivativeId\":11,\"boxes\":" + many + "}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(REDACT).header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseDerivativeId\":11,\"boxes\":[{\"x\":0,\"y\":0,\"width\":0,\"height\":5}]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 가림_요청은_경로와_본문을_넘기고_새_사본을_돌려준다() throws Exception {
        when(service.redact(eq(7L), eq(5L), eq(9L), any()))
                .thenReturn(new ReportPhotoRedactionResponse(12L, 2, FileDerivativeStatus.READY, true));

        mockMvc.perform(post(REDACT).header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseDerivativeId\":11,\"boxes\":[{\"x\":10,\"y\":20,\"width\":30,\"height\":40}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_PHOTO_REDACT_SUCCESS"))
                .andExpect(jsonPath("$.data.derivativeId").value(12))
                .andExpect(jsonPath("$.data.derivativeStatus").value("READY"))
                .andExpect(jsonPath("$.data.publicationWithdrawn").value(true));

        verify(service).redact(7L, 5L, 9L, new ReportPhotoRedactionRequest(
                11L, List.of(new ReportPhotoRedactionRequest.Box(10, 20, 30, 40))));
    }

    @Test
    void 그사이_새_사본이_생기면_409를_그대로_준다() throws Exception {
        when(service.redact(eq(7L), eq(5L), eq(9L), any()))
                .thenThrow(new BusinessException(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT,
                        Map.of("latestDerivativeId", 13L)));

        mockMvc.perform(post(REDACT).header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseDerivativeId\":11,\"boxes\":[{\"x\":1,\"y\":1,\"width\":1,\"height\":1}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEDIA_DERIVATIVE_STATE_CONFLICT"));
    }
}
