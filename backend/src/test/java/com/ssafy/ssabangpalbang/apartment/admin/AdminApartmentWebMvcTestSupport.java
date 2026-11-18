package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.mockito.Mockito.when;

/**
 * 관리자 아파트·실거래 컨트롤러 {@code @WebMvcTest}의 BE-071 관리자 세션 준비(AdminSecurityPolicyTest와 같은 방식).
 *
 * <p>세션 저장소·관리자 계정 저장소를 mock으로 두고, 기본으로 {@code APARTMENT} 권한 관리자(id {@link #ADMIN_ID})가
 * 로그인한 상태로 만든다. {@link #performAsAdmin}은 세션 쿠키와 XSRF 쿠키·헤더를 붙여 보낸다. 하위 클래스는
 * {@code @Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, ...})}로 실제 보안 체인을 올린다.
 */
public abstract class AdminApartmentWebMvcTestSupport {

    protected static final long ADMIN_ID = 7L;
    protected static final String SESSION = "apartment-admin-session";
    protected static final String XSRF = "apartment-admin-xsrf";

    @Autowired
    protected MockMvc mockMvc;

    @MockitoBean
    protected JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    protected AdminSessionStore adminSessionStore;

    @MockitoBean
    protected AdminAccountRepository adminAccountRepository;

    @BeforeEach
    void signInApartmentAdmin() {
        signedIn(AdminPermission.APARTMENT);
    }

    /** 세션 {@link #SESSION}을 주어진 권한의 활성 관리자({@link #ADMIN_ID})로 만든다. */
    protected void signedIn(AdminPermission first, AdminPermission... rest) {
        AdminAccount account = AdminAccount.create("apartment-admin", "hash", "아파트 운영자", Set.copyOf(EnumSet.of(first, rest)));
        ReflectionTestUtils.setField(account, "id", ADMIN_ID);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminSessionStore.touch(SESSION)).thenReturn(Optional.of(ADMIN_ID));
        when(adminAccountRepository.findById(ADMIN_ID)).thenReturn(Optional.of(account));
    }

    /** 관리자 세션 쿠키와 XSRF 쿠키·헤더를 붙여 요청한다. */
    protected ResultActions performAsAdmin(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(adminSession()));
    }

    /** 관리자 세션 쿠키 + XSRF 쿠키·헤더. 관리자 웹은 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 되돌려 보낸다. */
    protected static RequestPostProcessor adminSession() {
        return request -> {
            request.setCookies(new Cookie(SESSION_COOKIE_NAME, SESSION), new Cookie("XSRF-TOKEN", XSRF));
            request.addHeader("X-XSRF-TOKEN", XSRF);
            return request;
        };
    }

    /**
     * XSRF 쿠키·헤더만(세션 없음). 보안 체인은 CSRF 검사를 인가보다 먼저 하므로, 변경 요청에서 "세션 없음 401"을 보려면
     * XSRF는 맞게 보내야 한다(둘 다 없으면 CSRF 403).
     */
    protected static RequestPostProcessor xsrfWithoutSession() {
        return request -> {
            request.setCookies(new Cookie("XSRF-TOKEN", XSRF));
            request.addHeader("X-XSRF-TOKEN", XSRF);
            return request;
        };
    }

    /** 세션 쿠키만(XSRF 없음). */
    protected static RequestPostProcessor sessionWithoutXsrf() {
        return request -> {
            request.setCookies(new Cookie(SESSION_COOKIE_NAME, SESSION));
            return request;
        };
    }
}
