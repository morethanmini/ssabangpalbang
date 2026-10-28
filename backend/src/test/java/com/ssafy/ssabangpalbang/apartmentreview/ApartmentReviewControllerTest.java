package com.ssafy.ssabangpalbang.apartmentreview;

import com.ssafy.ssabangpalbang.apartmentreview.controller.ApartmentReviewController;
import com.ssafy.ssabangpalbang.apartmentreview.service.ApartmentReviewService;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ApartmentReviewController.class)
@Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
class ApartmentReviewControllerTest {

    private static final String ME = "/api/v1/apartments/15/reviews/me";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApartmentReviewService service;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void login() {
        when(jwtTokenProvider.parseAccessToken("tok")).thenReturn(7L);
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/apartments/15/reviews")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void 별점_범위_밖_501자_경험_유형_누락은_400이다() throws Exception {
        String longContent = "가".repeat(501);
        for (String body : new String[]{
                "{\"rating\":0.5,\"experienceType\":\"VISITED\"}",
                "{\"rating\":5.5,\"experienceType\":\"VISITED\"}",
                "{\"rating\":3,\"content\":\"" + longContent + "\",\"experienceType\":\"VISITED\"}",
                "{\"rating\":3}"
        }) {
            mockMvc.perform(put(ME).header("Authorization", "Bearer tok")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(service);
    }

    @Test
    void 내_리뷰가_없으면_data가_null이다() throws Exception {
        when(service.findMine(7L, 15L)).thenReturn(null);

        mockMvc.perform(get(ME).header("Authorization", "Bearer tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("APARTMENT_REVIEW_MY_SUCCESS"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void 없는_경험_유형으로_거르면_400이다() throws Exception {
        mockMvc.perform(get("/api/v1/apartments/15/reviews").param("experienceType", "OWNER")
                        .header("Authorization", "Bearer tok"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/apartments/15/reviews/summary").param("experienceType", "OWNER")
                        .header("Authorization", "Bearer tok"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 목록_size는_50까지다() throws Exception {
        mockMvc.perform(get("/api/v1/apartments/15/reviews").param("size", "51")
                        .header("Authorization", "Bearer tok"))
                .andExpect(status().isBadRequest());
    }
}
