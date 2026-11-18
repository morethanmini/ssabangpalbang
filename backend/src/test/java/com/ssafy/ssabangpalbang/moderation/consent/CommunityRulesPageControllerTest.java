package com.ssafy.ssabangpalbang.moderation.consent;

import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        value = CommunityRulesPageController.class,
        properties = "ssabangpalbang.account-deletion.contact-email=help@example.com"
)
@Import(AuthSecurityConfiguration.class)
class CommunityRulesPageControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void 로그인하지_않아도_현재_버전_이용_규칙을_연다() throws Exception {
        mockMvc.perform(get("/community-rules"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(content().string(containsString("버전 " + UgcRulesAgreementService.CURRENT_VERSION)))
                .andExpect(content().string(containsString("<h2>3. 제재</h2>")))
                .andExpect(content().string(containsString("<li>욕설·비하·괴롭힘, 특정인을 겨냥한 공격</li>")))
                .andExpect(content().string(containsString("또는 메일 help@example.com")))
                .andExpect(content().string(not(containsString("{{SUPPORT_EMAIL}}"))));

        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 운영_메일_설정이_없으면_메일_안내만_빼고_보여_준다() {
        String page = new CommunityRulesPageController("").page().getBody();

        org.assertj.core.api.Assertions.assertThat(page)
                .contains("로그인 화면의 &quot;문의하기&quot;</li>")
                .doesNotContain("{{SUPPORT_EMAIL}}")
                .doesNotContain("또는 메일");
    }

    @Test
    void 페이지는_조회만_받는다() throws Exception {
        mockMvc.perform(post("/community-rules"))
                .andExpect(status().is4xxClientError());
    }
}
