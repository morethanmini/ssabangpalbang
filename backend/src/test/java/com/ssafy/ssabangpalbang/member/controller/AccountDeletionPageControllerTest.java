package com.ssafy.ssabangpalbang.member.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.domain.SocialProvider;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.service.WebAccountDeletionService;
import com.ssafy.ssabangpalbang.member.service.WebSocialAccountDeletionService;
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

    @MockitoBean
    private WebSocialAccountDeletionService webSocialAccountDeletionService;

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
    void 두_삭제_화면은_확장된_파기_범위와_남는_자료_백업_처리를_같은_문구로_안내한다() throws Exception {
        when(webSocialAccountDeletionService.verify(
                SocialProvider.KAKAO,
                "code",
                "state"
        )).thenReturn("confirm-token");

        String formPage = mockMvc.perform(get("/account/delete"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String socialPage = mockMvc.perform(get("/account/delete/oauth/kakao/callback")
                        .param("code", "code")
                        .param("state", "state"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String page : new String[]{formPage, socialPage}) {
            org.assertj.core.api.Assertions.assertThat(page)
                    .contains("내가 보낸 팔로우·스터디 신청 알림, 스터디 신청 소개글")
                    .contains("채팅과 보낸 쪽지는 익명화된 닉네임(탈퇴회원#…)으로 보여요")
                    .contains("작성자가 \"탈퇴한 회원\"으로")
                    .contains("선택하면 제목·본문까지 지워요")
                    .contains("제목·소개·공지·모임 장소는 스터디원과 함께 쓴 공동 기록이라 남아요")
                    .contains("운영 백업에는 최대 30일(복구용 최신 백업 1개는 다음 백업이 생길 때까지) 남았다가 지워져요")
                    .contains("아파트 리뷰와 보낸 쪽지도 함께 삭제")
                    .doesNotContain("모든 백업에서 즉시");
        }
    }

    @Test
    void 소셜_본인_확인을_시작하면_제공자_로그인_화면으로_보낸다() throws Exception {
        when(webSocialAccountDeletionService.authorizeUrl(SocialProvider.KAKAO))
                .thenReturn("https://kauth.kakao.com/oauth/authorize?state=s");

        mockMvc.perform(get("/account/delete/oauth/kakao"))
                .andExpect(status().isFound())
                .andExpect(header().string(
                        "Location",
                        "https://kauth.kakao.com/oauth/authorize?state=s"
                ));
    }

    @Test
    void 소셜_콜백이_확인되면_확인_토큰을_담은_탈퇴_확인_화면을_보여준다() throws Exception {
        when(webSocialAccountDeletionService.verify(
                SocialProvider.NAVER,
                "code",
                "state"
        )).thenReturn("confirm-token");

        mockMvc.perform(get("/account/delete/oauth/naver/callback")
                        .param("code", "code")
                        .param("state", "state"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("본인 확인이 끝났어요")))
                .andExpect(content().string(containsString(
                        "<input type=\"hidden\" name=\"token\" value=\"confirm-token\">"
                )))
                .andExpect(content().string(containsString(
                        "action=\"/account/delete/social\""
                )));
    }

    @Test
    void 사용자가_소셜_로그인을_취소하면_확인하지_않고_안내한다() throws Exception {
        mockMvc.perform(get("/account/delete/oauth/kakao/callback")
                        .param("error", "access_denied"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("간편 로그인을 취소했거나")));

        verifyNoInteractions(webSocialAccountDeletionService);
    }

    @Test
    void 소셜_확인_토큰으로_탈퇴를_접수한다() throws Exception {
        when(webSocialAccountDeletionService.confirm("confirm-token", "회원탈퇴", false))
                .thenReturn(new WebAccountDeletionService.Result(
                        false,
                        OffsetDateTime.parse("2026-11-05T10:00:00+09:00")
                ));

        mockMvc.perform(post("/account/delete/social")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("token", "confirm-token")
                        .param("confirmationText", "회원탈퇴"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("계정 삭제 요청을 접수했어요")));
    }

    @Test
    void 확인_토큰이_만료됐으면_처음부터_다시_하라고_안내한다() throws Exception {
        when(webSocialAccountDeletionService.confirm("expired", "회원탈퇴", false))
                .thenThrow(new BusinessException(ErrorCode.AUTH_LOGIN_FAILED));

        mockMvc.perform(post("/account/delete/social")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("token", "expired")
                        .param("confirmationText", "회원탈퇴"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("확인 시간(10분)이 지났어요")));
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
