package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.moderation.dto.response.UgcRulesAgreementResponse;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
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

import java.util.Map;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UgcRulesAgreementController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class UgcRulesAgreementControllerTest {

    private static final String PATH = "/api/v1/members/me/ugc-rules-agreement";

    @Autowired MockMvc mockMvc;
    @MockitoBean UgcRulesAgreementService ugcRulesAgreementService;

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new AuthenticatedMember(7L), null)
        );
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 현재_규칙_버전과_내_동의_여부를_조회한다() throws Exception {
        when(ugcRulesAgreementService.getStatus(7L)).thenReturn(new UgcRulesAgreementResponse(1, false));

        mockMvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("UGC_RULES_AGREEMENT_SUCCESS"))
                .andExpect(jsonPath("$.data.currentVersion").value(1))
                .andExpect(jsonPath("$.data.agreed").value(false));
    }

    @Test
    void 본_규칙_버전으로_동의한다() throws Exception {
        when(ugcRulesAgreementService.agree(7L, 1)).thenReturn(new UgcRulesAgreementResponse(1, true));

        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("UGC_RULES_AGREED"))
                .andExpect(jsonPath("$.data.agreed").value(true));
    }

    @Test
    void 예전_규칙_버전으로_동의하면_409와_현재_버전을_준다() throws Exception {
        when(ugcRulesAgreementService.agree(7L, 2)).thenThrow(new BusinessException(
                ErrorCode.UGC_RULES_VERSION_MISMATCH, Map.of("currentVersion", 3)
        ));

        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"version\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UGC_RULES_VERSION_MISMATCH"))
                .andExpect(jsonPath("$.data.currentVersion").value(3));
    }

    @Test
    void 버전이_없거나_양수가_아니면_400이다() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(ugcRulesAgreementService);
    }
}
