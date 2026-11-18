package com.ssafy.ssabangpalbang.businessmetrics;
import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@WebMvcTest(controllers={BusinessPerformanceController.class,AdminBusinessPerformanceController.class})
@Import({AuthSecurityConfiguration.class,AdminSecurityConfiguration.class,GlobalExceptionHandler.class})
class BusinessPerformanceHttpTest {
    @Autowired MockMvc mvc;
    @MockitoBean BusinessPerformanceService service;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean AdminAccountRepository accounts;
    @MockitoBean AdminSessionStore sessions;
    @Test void appCannotReadGlobalBusinessStatsOrGrantItselfAccess()throws Exception{
        when(tokens.parseAccessToken("app")).thenReturn(7L);
        mvc.perform(get("/api/v1/admin/bm/performance?from=2026-10-30&to=2026-10-31").header("Authorization","Bearer app")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/admin/bm/businesses/1/metric-viewers/7").header("Authorization","Bearer app")).andExpect(status().isForbidden());
    }
    @Test void businessReadRequiresAppAuthentication()throws Exception{
        mvc.perform(get("/api/v1/business/performance?businessId=1&from=2026-10-30&to=2026-10-31")).andExpect(status().isUnauthorized());
    }
}
