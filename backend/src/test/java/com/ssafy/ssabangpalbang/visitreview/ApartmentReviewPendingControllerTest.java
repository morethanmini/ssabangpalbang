package com.ssafy.ssabangpalbang.visitreview;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.visitreview.dto.ReviewPendingResponse.Item;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ApartmentReviewPendingController.class)
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
class ApartmentReviewPendingControllerTest {

    private static final String URI = "/api/v1/members/me/apartment-review-pendings";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApartmentReviewPendingService service;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void 로그인하지_않으면_401이고_서비스는_호출되지_않는다() throws Exception {
        mockMvc.perform(get(URI)).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void 인증된_회원_본인의_대기만_조회한다() throws Exception {
        when(jwtTokenProvider.parseAccessToken("tok")).thenReturn(7L);
        when(service.listPending(7L)).thenReturn(List.of(
                new Item(3L, 15L, "래미안", 8L, 41L, Instant.parse("2026-10-26T01:00:00Z"))));

        mockMvc.perform(get(URI).header("Authorization", "Bearer tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("APARTMENT_REVIEW_PENDING_LIST_SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].pendingId").value(3))
                .andExpect(jsonPath("$.data.items[0].apartmentName").value("래미안"))
                .andExpect(jsonPath("$.data.items[0].fieldSessionId").value(41))
                .andExpect(jsonPath("$.data.items[0].memberId").doesNotExist());

        verify(service).listPending(7L);
    }

    @Test
    void 대기가_없으면_빈_목록이다() throws Exception {
        when(jwtTokenProvider.parseAccessToken("tok")).thenReturn(9L);
        when(service.listPending(9L)).thenReturn(List.of());

        mockMvc.perform(get(URI).header("Authorization", "Bearer tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
    }
}
