package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRankingResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRatingResponse;
import com.ssafy.ssabangpalbang.report.service.ReportPublicationService;
import com.ssafy.ssabangpalbang.report.service.ReportRatingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 공개본 조회(/report-publications/{id})와 같은 접두어라 두 컨트롤러를 같이 올려 경로가 섞이지 않는지 본다. */
@WebMvcTest({ReportRatingController.class, ReportPublicationController.class})
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
class ReportRatingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportRatingService service;

    @MockitoBean
    private ReportPublicationService publicationService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void login() {
        when(jwtTokenProvider.parseAccessToken("tok")).thenReturn(7L);
    }

    @Test
    void 랭킹_경로는_공개본_조회로_가지_않고_지역_코드를_그대로_넘긴다() throws Exception {
        when(service.ranking(7L, "11", "11680"))
                .thenReturn(new ReportRankingResponse("11", "11680", 3, true, List.of()));

        mockMvc.perform(get("/api/v1/report-publications/rankings").header("Authorization", "Bearer tok")
                        .param("cityCode", "11").param("districtCode", "11680"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_RANKING_SUCCESS"))
                .andExpect(jsonPath("$.data.insufficient").value(true));

        verifyNoInteractions(publicationService);
    }

    @Test
    void 지역_코드_형식이_틀리면_400이다() throws Exception {
        mockMvc.perform(get("/api/v1/report-publications/rankings").header("Authorization", "Bearer tok")
                        .param("cityCode", "1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/report-publications/rankings").header("Authorization", "Bearer tok")
                        .param("districtCode", "1168"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 별점은_1에서_5까지만_받는다() throws Exception {
        for (String body : new String[]{"{}", "{\"score\":0}", "{\"score\":6}"}) {
            mockMvc.perform(put("/api/v1/report-publications/3/rating").header("Authorization", "Bearer tok")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(service);
    }

    @Test
    void 별점_남기기와_지우기는_요약을_돌려준다() throws Exception {
        ReportRatingResponse summary = new ReportRatingResponse(new BigDecimal("4.0"), 1, 4, true);
        when(service.rate(7L, 3L, 4)).thenReturn(summary);

        mockMvc.perform(put("/api/v1/report-publications/3/rating").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"score\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_RATING_SAVE_SUCCESS"))
                .andExpect(jsonPath("$.data.myScore").value(4));
        mockMvc.perform(delete("/api/v1/report-publications/3/rating").header("Authorization", "Bearer tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_RATING_DELETE_SUCCESS"));

        verify(service).unrate(7L, 3L);
    }

    @Test
    void 로그인하지_않으면_랭킹도_볼_수_없다() throws Exception {
        mockMvc.perform(get("/api/v1/report-publications/rankings")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }
}
