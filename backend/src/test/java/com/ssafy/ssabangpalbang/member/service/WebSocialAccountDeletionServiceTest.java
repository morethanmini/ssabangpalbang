package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.auth.domain.SocialProvider;
import com.ssafy.ssabangpalbang.auth.oauth.SocialOAuthAuthorization;
import com.ssafy.ssabangpalbang.auth.oauth.SocialOAuthClientRegistry;
import com.ssafy.ssabangpalbang.auth.oauth.SocialOAuthProperties;
import com.ssafy.ssabangpalbang.auth.oauth.SocialOAuthUser;
import com.ssafy.ssabangpalbang.auth.repository.SocialAccountRepository;
import com.ssafy.ssabangpalbang.auth.repository.SocialMemberSnapshot;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WebSocialAccountDeletionServiceTest {

    private static final String BASE_URL = "https://ssabang.test";
    private static final String STATE_KEY = "account-deletion:oauth-state:";
    private static final String CONFIRM_KEY = "account-deletion:confirm:";

    private SocialOAuthClientRegistry socialOAuthClientRegistry;
    private SocialAccountRepository socialAccountRepository;
    private WebAccountDeletionService webAccountDeletionService;
    private MemberWithdrawalService memberWithdrawalService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private WebSocialAccountDeletionService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        socialOAuthClientRegistry = mock(SocialOAuthClientRegistry.class);
        socialAccountRepository = mock(SocialAccountRepository.class);
        webAccountDeletionService = mock(WebAccountDeletionService.class);
        memberWithdrawalService = mock(MemberWithdrawalService.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        service = new WebSocialAccountDeletionService(
                socialOAuthClientRegistry,
                new SocialOAuthProperties(
                        new SocialOAuthProperties.Provider("kakao-client", "kakao-secret"),
                        new SocialOAuthProperties.Provider("naver-client", "naver-secret")
                ),
                socialAccountRepository,
                webAccountDeletionService,
                memberWithdrawalService,
                redisTemplate,
                BASE_URL
        );
    }

    @Test
    void 카카오_로그인_주소에_웹_전용_콜백과_일회용_state를_담는다() {
        String url = service.authorizeUrl(SocialProvider.KAKAO);

        var params = UriComponentsBuilder.fromUriString(url).build().getQueryParams();
        assertThat(url).startsWith("https://kauth.kakao.com/oauth/authorize?");
        assertThat(params.getFirst("client_id")).isEqualTo("kakao-client");
        assertThat(params.getFirst("redirect_uri")).isEqualTo(
                "https://ssabang.test/account/delete/oauth/kakao/callback"
        );
        String state = params.getFirst("state");
        assertThat(state).hasSizeGreaterThanOrEqualTo(40);
        verify(valueOperations).set(
                STATE_KEY + state,
                "KAKAO",
                WebSocialAccountDeletionService.STATE_TTL
        );
    }

    @Test
    void 네이버_로그인_주소는_네이버_인가_화면으로_간다() {
        String url = service.authorizeUrl(SocialProvider.NAVER);

        assertThat(url).startsWith("https://nid.naver.com/oauth2.0/authorize?");
        assertThat(UriComponentsBuilder.fromUriString(url).build()
                .getQueryParams().getFirst("client_id")).isEqualTo("naver-client");
    }

    @Test
    void state가_맞으면_소셜_계정을_확인하고_10분짜리_확인_토큰을_준다() {
        when(valueOperations.getAndDelete(STATE_KEY + "state")).thenReturn("NAVER");
        when(socialOAuthClientRegistry.authenticate(
                eq(SocialProvider.NAVER),
                eq(new SocialOAuthAuthorization(
                        "code",
                        "https://ssabang.test/account/delete/oauth/naver/callback",
                        "state"
                ))
        )).thenReturn(new SocialOAuthUser("naver-user", null));
        when(socialAccountRepository.findMemberSnapshot(
                SocialProvider.NAVER,
                "naver-user"
        )).thenReturn(Optional.of(new SocialMemberSnapshot(
                7L, "a@b.c", "닉네임", null, "PALBANG", MemberStatus.ACTIVE
        )));

        String token = service.verify(SocialProvider.NAVER, "code", "state");

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(
                key.capture(),
                eq("7"),
                eq(WebSocialAccountDeletionService.CONFIRM_TOKEN_TTL)
        );
        assertThat(key.getValue()).isEqualTo(CONFIRM_KEY + token);
    }

    @Test
    void 저장된_state가_없거나_다른_제공자면_소셜_인증을_부르지_않는다() {
        when(valueOperations.getAndDelete(STATE_KEY + "forged")).thenReturn("KAKAO");

        assertErrorCode(
                () -> service.verify(SocialProvider.NAVER, "code", "forged"),
                ErrorCode.AUTH_SOCIAL_AUTHENTICATION_FAILED
        );
        verifyNoInteractions(socialOAuthClientRegistry, socialAccountRepository);
    }

    @Test
    void 가입하지_않은_소셜_계정이면_확인_토큰을_주지_않는다() {
        when(valueOperations.getAndDelete(STATE_KEY + "state")).thenReturn("KAKAO");
        when(socialOAuthClientRegistry.authenticate(
                eq(SocialProvider.KAKAO),
                any()
        )).thenReturn(new SocialOAuthUser("unknown", null));
        when(socialAccountRepository.findMemberSnapshot(
                SocialProvider.KAKAO,
                "unknown"
        )).thenReturn(Optional.empty());

        assertErrorCode(
                () -> service.verify(SocialProvider.KAKAO, "code", "state"),
                ErrorCode.AUTH_LOGIN_FAILED
        );
        verify(valueOperations, never()).set(
                anyString(),
                anyString(),
                eq(WebSocialAccountDeletionService.CONFIRM_TOKEN_TTL)
        );
    }

    @Test
    void 확인_토큰은_한_번만_써서_웹_탈퇴를_접수한다() {
        WebAccountDeletionService.Result accepted = new WebAccountDeletionService.Result(
                false,
                OffsetDateTime.parse("2026-11-05T10:00:00+09:00")
        );
        when(valueOperations.getAndDelete(CONFIRM_KEY + "token")).thenReturn("7");
        when(webAccountDeletionService.requestFor(7L, true)).thenReturn(accepted);

        assertThat(service.confirm("token", "회원탈퇴", true)).isEqualTo(accepted);
        verify(memberWithdrawalService).validateConfirmationText("회원탈퇴");
    }

    @Test
    void 만료되거나_이미_쓴_확인_토큰은_거절한다() {
        when(valueOperations.getAndDelete(CONFIRM_KEY + "used")).thenReturn(null);

        assertErrorCode(
                () -> service.confirm("used", "회원탈퇴", false),
                ErrorCode.AUTH_LOGIN_FAILED
        );
        verifyNoInteractions(webAccountDeletionService);
    }

    private void assertErrorCode(Runnable call, ErrorCode expected) {
        BusinessException exception = catchThrowableOfType(
                call::run,
                BusinessException.class
        );
        assertThat(exception.getErrorCode()).isEqualTo(expected);
    }
}
