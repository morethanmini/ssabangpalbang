package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.report.dto.response.FieldVisitPhotoPreapprovalResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.service.FieldVisitPhotoPreapprovalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FieldVisitPhotoPreapprovalController.class)
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
class FieldVisitPhotoPreapprovalControllerTest {
    private static final String BASE = "/api/v1/studies/31/field-visit/publication-photos";
    @Autowired private MockMvc mvc;
    @MockitoBean private FieldVisitPhotoPreapprovalService service;
    @MockitoBean private JwtTokenProvider tokens;

    @BeforeEach
    void login() {
        when(tokens.parseAccessToken("photo-test")).thenReturn(7L);
    }

    @Test
    void 인증_없이_사진_목록을_조회할_수_없다() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void 진행_중_세션의_사진_목록과_사진_공개_여부를_반환한다() throws Exception {
        when(service.myPhotos(7L, 31L)).thenReturn(new FieldVisitPhotoPreapprovalResponse(16L, List.of(), true, false));
        mvc.perform(get(BASE).header("Authorization", "Bearer photo-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value(16))
                .andExpect(jsonPath("$.data.photos").isEmpty())
                .andExpect(jsonPath("$.data.photosPublic").value(true));
    }

    @Test
    void 사진_공개_여부는_필수이고_인증된_회원_ID로_처리한다() throws Exception {
        String url = "/api/v1/studies/31/field-visit/photo-publication";
        mvc.perform(put(url).header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);

        mvc.perform(put(url).header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"photosPublic\":true}"))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(service).setPhotosPublic(7L, 31L, true);
    }

    @Test
    void 승인_사본_ID는_필수이고_양수여야_한다() throws Exception {
        for (String body : List.of("{}", "{\"derivativeId\":0}")) {
            mvc.perform(put(BASE + "/12").header("Authorization", "Bearer photo-test")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void 승인_및_철회는_인증된_사진_작성자_ID로_처리한다() throws Exception {
        mvc.perform(put(BASE + "/12").header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"derivativeId\":112}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_VISIT_PHOTO_PREAPPROVAL_APPROVE_SUCCESS"));
        mvc.perform(delete(BASE + "/12").header("Authorization", "Bearer photo-test"))
                .andExpect(status().isOk());
        verify(service).approve(7L, 31L, 12L, 112L);
        verify(service).revoke(7L, 31L, 12L);
    }

    @Test
    void 다른_작성자의_사진_승인은_403이다() throws Exception {
        doThrow(new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN))
                .when(service).approve(7L, 31L, 12L, 112L);
        mvc.perform(put(BASE + "/12").header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"derivativeId\":112}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 기록_공개_미리_동의는_값이_필수이고_인증된_회원_ID로_처리한다() throws Exception {
        String url = "/api/v1/studies/31/field-visit/publication-consent";
        mvc.perform(put(url).header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);

        mvc.perform(put(url).header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"consented\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_VISIT_PUBLICATION_CONSENT_SET_SUCCESS"));
        verify(service).setPublicationConsent(7L, 31L, true);
    }

    @Test
    void 잘_가려졌다는_확인은_사본_ID가_필수이고_인증된_회원_ID로_처리한다() throws Exception {
        mvc.perform(post(BASE + "/12/confirm").header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);

        when(service.confirm(7L, 31L, 12L, 112L)).thenReturn(
                new ReportPhotoRedactionResponse(112L, 1, FileDerivativeStatus.READY, false));
        mvc.perform(post(BASE + "/12/confirm").header("Authorization", "Bearer photo-test")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"derivativeId\":112}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_VISIT_PHOTO_PREAPPROVAL_CONFIRM_SUCCESS"))
                .andExpect(jsonPath("$.data.derivativeStatus").value("READY"));
    }
}
