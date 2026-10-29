package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.report.dto.response.CumulativeReportResponse;
import com.ssafy.ssabangpalbang.report.service.CumulativeReportService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CumulativeReportController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class CumulativeReportControllerTest {

    private static final String URI = "/api/v1/apartments/{apartmentId}/reports/cumulative";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CumulativeReportService cumulativeReportService;

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new AuthenticatedMember(1L), null)
        );
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 누적_리포트를_방문일과_출처와_함께_반환한다() throws Exception {
        LocalDate visitedOn = LocalDate.of(2026, 10, 20);
        OffsetDateTime completedAt = OffsetDateTime.parse("2026-10-20T18:00:00+09:00");
        when(cumulativeReportService.getCumulative(eq(1L), eq(7L)))
                .thenReturn(new CumulativeReportResponse(
                        7L, 1, visitedOn, visitedOn,
                        List.of(new CumulativeReportResponse.Visit(48L, visitedOn, "제목", "요약", completedAt)),
                        List.of(new CumulativeReportResponse.Category(
                                "주차·차량", List.of(), null, null,
                                List.of(new CumulativeReportResponse.Entry(48L, visitedOn, "좁아요", 0, 2))
                        )),
                        OffsetDateTime.parse("2026-10-29T10:00:00+09:00"),
                        "3f9a1c0d7b2e4a65",
                        CumulativeReportResponse.ACCESS_SCOPE_ACTIVE_MEMBER,
                        1
                ));

        mockMvc.perform(get(URI, 7L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_CUMULATIVE_SUCCESS"))
                .andExpect(jsonPath("$.data.visitCount").value(1))
                .andExpect(jsonPath("$.data.lastVisitedOn").value("2026-10-20"))
                .andExpect(jsonPath("$.data.visits[0].reportId").value(48))
                .andExpect(jsonPath("$.data.categories[0].entries[0].visitedOn").value("2026-10-20"))
                .andExpect(jsonPath("$.data.categories[0].entries[0].cautionOpinionCount").value(2))
                .andExpect(jsonPath("$.data.visits[0].completedAt").value("2026-10-20T18:00:00+09:00"))
                .andExpect(jsonPath("$.data.generatedAt").value("2026-10-29T10:00:00+09:00"))
                .andExpect(jsonPath("$.data.refreshingSourceCount").value(1))
                .andExpect(jsonPath("$.data.sourceVersion").value("3f9a1c0d7b2e4a65"))
                .andExpect(jsonPath("$.data.accessScope").value("ACTIVE_MEMBER"));
    }

    @Test
    void 없는_단지는_404다() throws Exception {
        when(cumulativeReportService.getCumulative(eq(1L), eq(999L)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));

        mockMvc.perform(get(URI, 999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APARTMENT_NOT_FOUND"));
    }

    @Test
    void 숫자가_아닌_단지_ID는_400이다() throws Exception {
        mockMvc.perform(get(URI, "abc"))
                .andExpect(status().isBadRequest());
    }
}
