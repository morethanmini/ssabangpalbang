package com.ssafy.ssabangpalbang.fieldvisit.photojob.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityDecision;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.dto.response.PhotoJobStatusResponse;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.response.PhotoJobResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PhotoJobController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class PhotoJobControllerTest {

    private static final String BASE =
            "/api/v1/studies/{studyId}/field-visit/records/{recordId}/photo-job";
    private static final OffsetDateTime REQUESTED_AT =
            OffsetDateTime.of(2026, 10, 22, 20, 0, 0, 0, ZoneOffset.ofHours(9));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PhotoJobService photoJobService;

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new AuthenticatedMember(42L), null)
        );
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 상태_조회는_품질_결과와_가능한_조작을_돌려준다() throws Exception {
        when(photoJobService.get(7L, 42L, 900L)).thenReturn(reviewRequired());

        mockMvc.perform(get(BASE, 7L, 900L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_JOB_STATUS_SUCCESS"))
                .andExpect(jsonPath("$.data.jobId").value("pjob-1"))
                .andExpect(jsonPath("$.data.status").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.data.quality.verdict").value("RETAKE_RECOMMENDED"))
                .andExpect(jsonPath("$.data.quality.issues[0]").value("BLURRY"))
                .andExpect(jsonPath("$.data.quality.captionPolicy").value("UNCERTAIN_ONLY"))
                .andExpect(jsonPath("$.data.canCancel").value(true))
                .andExpect(jsonPath("$.data.canRetry").value(false));
    }

    @Test
    void 재촬영_선택을_저장한다() throws Exception {
        when(photoJobService.decide(7L, 42L, 900L, PhotoQualityDecision.USE_AS_IS))
                .thenReturn(new PhotoJobService.Result(
                        PhotoJobResponseCode.FIELD_PHOTO_JOB_DECISION_SAVED,
                        reviewRequired()
                ));

        mockMvc.perform(put(BASE + "/quality-decision", 7L, 900L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"USE_AS_IS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_JOB_DECISION_SAVED"));
    }

    @Test
    void 잘못된_선택_값은_400이고_서비스를_호출하지_않는다() throws Exception {
        mockMvc.perform(put(BASE + "/quality-decision", 7L, 900L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DELETE\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put(BASE + "/quality-decision", 7L, 900L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(photoJobService);
    }

    @Test
    void 재시도_불가는_409로_응답한다() throws Exception {
        when(photoJobService.retry(7L, 42L, 900L)).thenThrow(
                new BusinessException(ErrorCode.FIELD_PHOTO_JOB_RETRY_NOT_ALLOWED)
        );

        mockMvc.perform(post(BASE + "/retry", 7L, 900L))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_JOB_RETRY_NOT_ALLOWED"));
    }

    @Test
    void 취소한다() throws Exception {
        when(photoJobService.cancel(7L, 42L, 900L)).thenReturn(new PhotoJobService.Result(
                PhotoJobResponseCode.FIELD_PHOTO_JOB_CANCELED,
                reviewRequired()
        ));

        mockMvc.perform(post(BASE + "/cancel", 7L, 900L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_JOB_CANCELED"));
    }

    private static PhotoJobStatusResponse reviewRequired() {
        return new PhotoJobStatusResponse(
                "pjob-1",
                900L,
                PhotoJobStage.QUALITY_CHECK,
                PhotoJobStatus.REVIEW_REQUIRED,
                1,
                new PhotoJobStatusResponse.Quality(
                        PhotoQualityVerdict.RETAKE_RECOMMENDED,
                        List.of("BLURRY"),
                        PhotoCaptionPolicy.UNCERTAIN_ONLY,
                        "photo-quality-v1"
                ),
                null,
                null,
                null,
                false,
                true,
                REQUESTED_AT,
                REQUESTED_AT.plusSeconds(2)
        );
    }
}
