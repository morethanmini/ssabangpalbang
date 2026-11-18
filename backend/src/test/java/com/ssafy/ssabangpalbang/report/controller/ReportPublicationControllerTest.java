package com.ssafy.ssabangpalbang.report.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextOverride;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPublicationTextOverrideRequest;
import com.ssafy.ssabangpalbang.report.service.ReportPublicationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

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

@WebMvcTest(ReportPublicationController.class)
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
class ReportPublicationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportPublicationService service;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void login() {
        when(jwtTokenProvider.parseAccessToken("tok")).thenReturn(7L);
    }

    @Test
    void 로그인하지_않으면_공개본도_볼_수_없다() throws Exception {
        mockMvc.perform(get("/api/v1/report-publications/3")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void 사본_ID가_없으면_400이다() throws Exception {
        mockMvc.perform(put("/api/v1/reports/5/publication/photos/9").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 동의하면_바로_공개를_시도하고_스터디장이_지금_공개할_수_없어도_동의는_성공한다() throws Exception {
        mockMvc.perform(put("/api/v1/reports/5/publication/consent").header("Authorization", "Bearer tok"))
                .andExpect(status().isOk());
        verify(service).consent(7L, 5L);
        verify(service).publishIfAllConsented(5L);

        doThrow(new BusinessException(ErrorCode.UGC_RULES_AGREEMENT_REQUIRED))
                .when(service).publishIfAllConsented(6L);
        mockMvc.perform(put("/api/v1/reports/6/publication/consent").header("Authorization", "Bearer tok"))
                .andExpect(status().isOk());
    }

    @Test
    void 사본_승인은_경로와_본문의_ID를_그대로_넘긴다() throws Exception {
        mockMvc.perform(put("/api/v1/reports/5/publication/photos/9").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"derivativeId\":11}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_PHOTO_APPROVE_SUCCESS"));

        verify(service).approvePhoto(7L, 5L, 9L, 11L);
    }

    @Test
    void 철회_API는_DELETE로_각_서비스를_부른다() throws Exception {
        mockMvc.perform(delete("/api/v1/reports/5/publication").header("Authorization", "Bearer tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_WITHDRAW_SUCCESS"));
        mockMvc.perform(delete("/api/v1/reports/5/publication/consent").header("Authorization", "Bearer tok"))
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_CONSENT_REVOKE_SUCCESS"));
        mockMvc.perform(delete("/api/v1/reports/5/publication/photos/9").header("Authorization", "Bearer tok"))
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_PHOTO_REVOKE_SUCCESS"));

        verify(service).withdraw(7L, 5L);
        verify(service).revokeConsent(7L, 5L);
        verify(service).revokePhotoApproval(7L, 5L, 9L);
    }

    @Test
    void 문장_가림은_본문을_그대로_넘기고_되돌리기는_fieldKey_쿼리로_받는다() throws Exception {
        mockMvc.perform(put("/api/v1/reports/5/publication/text-overrides").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fieldKey\":\"categories.0.participantOpinions.1.summary\",\"action\":\"HIDE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_TEXT_OVERRIDE_SAVE_SUCCESS"));
        mockMvc.perform(delete("/api/v1/reports/5/publication/text-overrides")
                        .param("fieldKey", "summary").header("Authorization", "Bearer tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_TEXT_OVERRIDE_DELETE_SUCCESS"));

        verify(service).saveTextOverride(7L, 5L, new ReportPublicationTextOverrideRequest(
                "categories.0.participantOpinions.1.summary", ReportPublicationTextOverride.Action.HIDE));
        verify(service).deleteTextOverride(7L, 5L, "summary");
    }

    @Test
    void 문장_고치기_REPLACE는_재동의_정책_결정_전이라_400이다() throws Exception {
        mockMvc.perform(put("/api/v1/reports/5/publication/text-overrides").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fieldKey\":\"summary\",\"action\":\"REPLACE\",\"text\":\"새 문장\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));

        verifyNoInteractions(service);
    }

    @Test
    void 로그인하지_않으면_문장을_가리거나_되돌리지_못한다() throws Exception {
        mockMvc.perform(put("/api/v1/reports/5/publication/text-overrides")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fieldKey\":\"summary\",\"action\":\"HIDE\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/reports/5/publication/text-overrides").param("fieldKey", "summary"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void 문장_가림에_필드나_동작이_없으면_400이다() throws Exception {
        mockMvc.perform(put("/api/v1/reports/5/publication/text-overrides").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"HIDE\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/reports/5/publication/text-overrides").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fieldKey\":\"summary\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/v1/reports/5/publication/text-overrides").header("Authorization", "Bearer tok"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 미동의_작성자가_있으면_409와_인원수를_준다() throws Exception {
        doThrow(new BusinessException(ErrorCode.REPORT_PUBLICATION_CONSENT_MISSING,
                Map.of("requiredCount", 2, "consentedCount", 1L)))
                .when(service).publish(7L, 5L);

        mockMvc.perform(post("/api/v1/reports/5/publication").header("Authorization", "Bearer tok"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPORT_PUBLICATION_CONSENT_MISSING"));
    }
}
