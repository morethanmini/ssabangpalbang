package com.ssafy.ssabangpalbang.apartment.catalog;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.stereotype.Controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ReviewedApartmentImagesHttpTest.EmptyController.class)
@Import(AuthSecurityConfiguration.class)
class ReviewedApartmentImagesHttpTest {
    @Controller static class EmptyController {}
    @Autowired MockMvc http;
    @MockitoBean JwtTokenProvider jwt;
    private static final String PATH = "/" + ReviewedApartmentImages.PREFIX;

    @Test void everyReviewedImageIsServedWithoutCredentialsAndExcludedCodesCannotOverlap() throws Exception {
        assertThat(ReviewedApartmentImages.CODES).hasSize(20).doesNotContainAnyElementsOf(KaptCatalogExclusions.codes());
        for (String code : ReviewedApartmentImages.CODES) {
            byte[] body = http.perform(get(PATH + code + ".webp")).andExpect(status().isOk())
                    .andExpect(content().contentType("image/webp")).andReturn().getResponse().getContentAsByteArray();
            assertThat(new String(body, 8, 4, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("WEBP");
        }
        http.perform(head(PATH + "A10019837.webp")).andExpect(status().isOk());
    }

    @Test void unverifiedImagesAreNotPublishedAndOtherRoutesStayProtected() throws Exception {
        for (String code : new String[]{"A10019905","A10019936","A10019942","A10019978"}) {
            http.perform(get(PATH + code + ".webp")).andExpect(status().isNotFound());
        }
        http.perform(post(PATH + "A10019837.webp")).andExpect(status().isUnauthorized());
        http.perform(get("/api/v1/members/me")).andExpect(status().isUnauthorized());
    }
}
