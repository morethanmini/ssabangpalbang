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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;

/**
 * 비밀번호가 없는 네이버·카카오 가입자가 웹 계정 삭제 페이지에서 본인 확인하는 흐름이다.
 *
 * <ol>
 *   <li>{@link #authorizeUrl}: 일회용 state를 저장하고 제공자 로그인 화면 주소를 만든다.</li>
 *   <li>{@link #verify}: 콜백의 state·인가 코드로 소셜 계정을 확인하고 10분짜리 확인 토큰을 준다.</li>
 *   <li>{@link #confirm}: 확인 토큰·확인 문구로 비밀번호 경로와 같은 탈퇴 절차를 밟는다.</li>
 * </ol>
 *
 * <p>콜백 주소는 앱 로그인용 {@code /oauth/{provider}/callback}과 다른 웹 전용 주소라
 * 각 제공자 콘솔에 따로 등록해야 한다.
 */
@Service
public class WebSocialAccountDeletionService {

    static final Duration STATE_TTL = Duration.ofMinutes(10);
    static final Duration CONFIRM_TOKEN_TTL = Duration.ofMinutes(10);
    private static final String STATE_KEY_PREFIX = "account-deletion:oauth-state:";
    private static final String CONFIRM_KEY_PREFIX = "account-deletion:confirm:";

    private final SecureRandom secureRandom = new SecureRandom();

    private final SocialOAuthClientRegistry socialOAuthClientRegistry;
    private final SocialOAuthProperties socialOAuthProperties;
    private final SocialAccountRepository socialAccountRepository;
    private final WebAccountDeletionService webAccountDeletionService;
    private final MemberWithdrawalService memberWithdrawalService;
    private final StringRedisTemplate redisTemplate;
    private final String publicBaseUrl;

    public WebSocialAccountDeletionService(
            SocialOAuthClientRegistry socialOAuthClientRegistry,
            SocialOAuthProperties socialOAuthProperties,
            SocialAccountRepository socialAccountRepository,
            WebAccountDeletionService webAccountDeletionService,
            MemberWithdrawalService memberWithdrawalService,
            StringRedisTemplate redisTemplate,
            @Value("${ssabangpalbang.account-deletion.public-base-url:http://127.0.0.1:8080}")
            String publicBaseUrl
    ) {
        this.socialOAuthClientRegistry = socialOAuthClientRegistry;
        this.socialOAuthProperties = socialOAuthProperties;
        this.socialAccountRepository = socialAccountRepository;
        this.webAccountDeletionService = webAccountDeletionService;
        this.memberWithdrawalService = memberWithdrawalService;
        this.redisTemplate = redisTemplate;
        this.publicBaseUrl = publicBaseUrl;
    }

    public String authorizeUrl(SocialProvider provider) {
        String state = randomToken();
        redisTemplate.opsForValue().set(
                STATE_KEY_PREFIX + state,
                provider.name(),
                STATE_TTL
        );
        return switch (provider) {
            case KAKAO -> UriComponentsBuilder
                    .fromUriString("https://kauth.kakao.com/oauth/authorize")
                    .queryParam("response_type", "code")
                    .queryParam("client_id", socialOAuthProperties.kakao().clientId())
                    .queryParam("redirect_uri", callbackUrl(provider))
                    .queryParam("state", state)
                    .encode()
                    .toUriString();
            case NAVER -> UriComponentsBuilder
                    .fromUriString("https://nid.naver.com/oauth2.0/authorize")
                    .queryParam("response_type", "code")
                    .queryParam("client_id", socialOAuthProperties.naver().clientId())
                    .queryParam("redirect_uri", callbackUrl(provider))
                    .queryParam("state", state)
                    .encode()
                    .toUriString();
        };
    }

    /**
     * @return 탈퇴 확인 화면에 숨겨 보낼 일회용 확인 토큰
     */
    public String verify(SocialProvider provider, String code, String state) {
        if (isBlank(code) || isBlank(state)) {
            throw new BusinessException(ErrorCode.AUTH_SOCIAL_AUTHENTICATION_FAILED);
        }
        String savedProvider = redisTemplate.opsForValue()
                .getAndDelete(STATE_KEY_PREFIX + state);
        if (!provider.name().equals(savedProvider)) {
            throw new BusinessException(ErrorCode.AUTH_SOCIAL_AUTHENTICATION_FAILED);
        }

        SocialOAuthUser socialUser = socialOAuthClientRegistry.authenticate(
                provider,
                new SocialOAuthAuthorization(code, callbackUrl(provider), state)
        );
        SocialMemberSnapshot member = socialAccountRepository
                .findMemberSnapshot(provider, socialUser.socialUserId())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.AUTH_LOGIN_FAILED
                ));

        String token = randomToken();
        redisTemplate.opsForValue().set(
                CONFIRM_KEY_PREFIX + token,
                String.valueOf(member.memberId()),
                CONFIRM_TOKEN_TTL
        );
        return token;
    }

    public WebAccountDeletionService.Result confirm(
            String token,
            String confirmationText,
            boolean deleteContents
    ) {
        memberWithdrawalService.validateConfirmationText(confirmationText);
        if (isBlank(token)) {
            throw new BusinessException(ErrorCode.AUTH_LOGIN_FAILED);
        }
        String memberId = redisTemplate.opsForValue()
                .getAndDelete(CONFIRM_KEY_PREFIX + token);
        if (memberId == null) {
            throw new BusinessException(ErrorCode.AUTH_LOGIN_FAILED);
        }
        return webAccountDeletionService.requestFor(
                Long.valueOf(memberId),
                deleteContents
        );
    }

    String callbackUrl(SocialProvider provider) {
        return publicBaseUrl + "/account/delete/oauth/"
                + provider.name().toLowerCase(Locale.ROOT) + "/callback";
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
