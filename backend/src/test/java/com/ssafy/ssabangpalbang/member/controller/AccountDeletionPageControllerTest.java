package com.ssafy.ssabangpalbang.member.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.service.WebAccountDeletionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        value = AccountDeletionPageController.class,
        properties = "ssabangpalbang.account-deletion.contact-email=help@example.com"
)
@Import(AuthSecurityConfiguration.class)
class AccountDeletionPageControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private WebAccountDeletionService webAccountDeletionService;

    @Test
    void 로그인하지_않아도_삭제_요청_페이지를_연다() throws Exception {
        mockMvc.perform(get("/account/delete"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(header().string(
                        "Content-Security-Policy",
                        containsString("frame-ancestors 'none'")
                ))
                .andExpect(content().string(containsString(
                        "<form method=\"post\" action=\"/account/delete\">"
                )))
                .andExpect(content().string(containsString("14일 동안")))
                .andExpect(content().string(containsString(
                        "mailto:help@example.com"
                )));

        verifyNoInteractions(jwtTokenProvider, webAccountDeletionService);
    }

    @Test
    void 접수되면_파기_예정_시각과_복구_방법을_보여준다() throws Exception {
        when(webAccountDeletionService.request(
                "dain@example.com",
                "Ssafy1234",
                "회원탈퇴",
                true
        )).thenReturn(new WebAccountDeletionService.Result(
                false,
                OffsetDateTime.parse("2026-11-05T10:00:00+09:00")
        ));

        mockMvc.perform(post("/account/delete")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("email", "dain@example.com")
                        .param("password", "Ssafy1234")
                        .param("confirmationText", "회원탈퇴")
                        .param("deleteContents", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("계정 삭제 요청을 접수했어요")))
                .andExpect(content().string(containsString("2026년 11월 5일 10:00")));
    }

    @Test
    void 본인_확인에_실패하면_입력값을_되돌려_보여주지_않고_안내한다() throws Exception {
        String injected = "<script>alert(1)</script>@example.com";
        when(webAccountDeletionService.request(
                injected,
                "wrong",
                "회원탈퇴",
                false
        )).thenThrow(new BusinessException(ErrorCode.AUTH_LOGIN_FAILED));

        mockMvc.perform(post("/account/delete")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("email", injected)
                        .param("password", "wrong")
                        .param("confirmationText", "회원탈퇴"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("이메일 또는 비밀번호를 확인해 주세요")))
                .andExpect(content().string(not(containsString("<script>"))));
    }

    @Test
    void 진행_중인_임장이_있으면_정리_후_다시_요청하라고_안내한다() throws Exception {
        when(webAccountDeletionService.request(
                "dain@example.com",
                "Ssafy1234",
                "회원탈퇴",
                false
        )).thenThrow(new BusinessException(
                ErrorCode.MEMBER_WITHDRAWAL_FIELD_SESSION_IN_PROGRESS
        ));

        mockMvc.perform(post("/account/delete")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("email", "dain@example.com")
                        .param("password", "Ssafy1234")
                        .param("confirmationText", "회원탈퇴"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("진행 중인 임장이 있어요")));
    }
}
