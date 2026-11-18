package com.ssafy.ssabangpalbang.batch.web;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeBackfillService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeCalibrationService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeBackfillRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeBackfillResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeCalibrationResponse;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.batch.config.BatchInternalSecurityConfiguration;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 거리 추천 백필·보정 측정 내부 API: 내부 Token 401, limit·target 400, 동시 실행 409, 성공 200. 서비스는 mock이고 Token은 가짜 값이다.
 */
@WebMvcTest(AptSeqGeocodeInternalController.class)
@Import({
        BatchInternalSecurityConfiguration.class,
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = "batch.internal-token=batch-test-token")
class AptSeqGeocodeInternalControllerTest {

    private static final String BACKFILL = "/internal/v1/batch/apt-seq-geocodes/backfill";
    private static final String CALIBRATION = "/internal/v1/batch/apt-seq-geocodes/calibration";
    private static final String VALID_TOKEN = "Bearer batch-test-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AptSeqGeocodeBackfillService backfillService;

    @MockitoBean
    private AptSeqGeocodeCalibrationService calibrationService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void Token이_없거나_틀리면_401이고_서비스를_부르지_않는다() throws Exception {
        mockMvc.perform(post(BACKFILL).contentType(MediaType.APPLICATION_JSON).content("{\"target\":\"PENDING\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BATCH_INTERNAL_AUTHENTICATION_FAILED"));
        mockMvc.perform(get(CALIBRATION).header(HttpHeaders.AUTHORIZATION, "Bearer wrong-token"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(backfillService, calibrationService);
    }

    @Test
    void 백필은_결과를_200으로_돌려준다() throws Exception {
        when(backfillService.backfill(new GeocodeBackfillRequest("PENDING", 500, null))).thenReturn(
                new GeocodeBackfillResponse("PENDING", 500, 420, 30, 5, 40, 0, 5, 560, 4512, false)
        );

        mockMvc.perform(post(BACKFILL).header(HttpHeaders.AUTHORIZATION, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"PENDING\",\"limit\":500}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("BATCH_APT_SEQ_GEOCODE_BACKFILL_DONE"))
                .andExpect(jsonPath("$.data.target").value("PENDING"))
                .andExpect(jsonPath("$.data.processed").value(500))
                .andExpect(jsonPath("$.data.geocoded").value(420))
                .andExpect(jsonPath("$.data.notFound").value(30))
                .andExpect(jsonPath("$.data.noAddress").value(5))
                .andExpect(jsonPath("$.data.skippedNoApartment").value(40))
                .andExpect(jsonPath("$.data.failed").value(0))
                .andExpect(jsonPath("$.data.unchangedRefreshed").value(5))
                .andExpect(jsonPath("$.data.kakaoCalls").value(560))
                .andExpect(jsonPath("$.data.remaining").value(4512))
                .andExpect(jsonPath("$.data.aborted").value(false));

        verify(backfillService).backfill(new GeocodeBackfillRequest("PENDING", 500, null));
    }

    @Test
    void limit_범위_밖과_target_오류는_400이다() throws Exception {
        for (String body : List.of(
                "{\"target\":\"PENDING\",\"limit\":0}",
                "{\"target\":\"PENDING\",\"limit\":1001}",
                "{\"target\":\"ALL\"}",
                "{\"limit\":10}"
        )) {
            mockMvc.perform(post(BACKFILL).header(HttpHeaders.AUTHORIZATION, VALID_TOKEN)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        }
        mockMvc.perform(post(BACKFILL).header(HttpHeaders.AUTHORIZATION, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"target\":\"PENDING\",\"limit\":0}"))
                .andExpect(jsonPath("$.data.field").value("limit"));

        verifyNoInteractions(backfillService);
    }

    @Test
    void 실행_중이면_409다() throws Exception {
        when(backfillService.backfill(any())).thenThrow(new BusinessException(ErrorCode.BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING));

        mockMvc.perform(post(BACKFILL).header(HttpHeaders.AUTHORIZATION, VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"target\":\"LINKED\",\"limit\":500}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING"));
    }

    @Test
    void 보정_측정은_집계를_200으로_돌려준다() throws Exception {
        Map<String, Integer> byStatus = new LinkedHashMap<>();
        byStatus.put("GEOCODED", 3);
        Map<String, Integer> buildYear = new LinkedHashMap<>();
        buildYear.put("0", 2);
        buildYear.put("3+", 1);
        when(calibrationService.calibrate()).thenReturn(new GeocodeCalibrationResponse(
                3, byStatus, 1, 1, 1, 0, 0, 0, 0, 0,
                new GeocodeCalibrationResponse.DistancePercentiles(55, 111, 111, 111, 2000),
                new GeocodeCalibrationResponse.GapPercentiles(218, 218),
                buildYear, 2
        ));

        mockMvc.perform(get(CALIBRATION).header(HttpHeaders.AUTHORIZATION, VALID_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("BATCH_APT_SEQ_GEOCODE_CALIBRATION_SUCCESS"))
                .andExpect(jsonPath("$.data.sampleSize").value(3))
                .andExpect(jsonPath("$.data.byStatus.GEOCODED").value(3))
                .andExpect(jsonPath("$.data.correctOutsideLegalDong").value(1))
                .andExpect(jsonPath("$.data.correctDistanceMeters.p99").value(111))
                .andExpect(jsonPath("$.data.rank1GapMeters.p50").value(218))
                .andExpect(jsonPath("$.data.buildYearDiffOfCorrect['3+']").value(1))
                .andExpect(jsonPath("$.data.buildingNamePresent").value(2));
    }
}
