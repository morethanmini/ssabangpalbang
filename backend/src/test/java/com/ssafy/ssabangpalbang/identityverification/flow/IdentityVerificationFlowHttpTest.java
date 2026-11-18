package com.ssafy.ssabangpalbang.identityverification.flow;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.*;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationSettings.Mode;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationViews.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({IdentityVerificationController.class,AdminVerifiedNameController.class})
@Import({AuthSecurityConfiguration.class,AdminSecurityConfiguration.class,GlobalExceptionHandler.class})
@TestPropertySource(properties="ssabangpalbang.identity-verification.storage-enabled=true")
class IdentityVerificationFlowHttpTest {
    static final String ROOT="/api/v1/identity-verifications/requests";
    static final UUID ID=UUID.fromString("00000000-0000-4000-8000-000000000001");
    static final Instant END=Instant.parse("2026-11-05T01:10:00Z");
    @Autowired MockMvc mvc;
    @MockitoBean IdentityVerificationFlow flow; @MockitoBean JwtTokenProvider tokens;
    @MockitoBean AdminSessionStore sessions; @MockitoBean AdminAccountRepository admins;
    @BeforeEach void auth(){when(tokens.parseAccessToken("app")).thenReturn(7L);}
    @Test void onlyAppJwtCanStartAndResponseHasNoVerifiedName() throws Exception {
        when(flow.start(eq(7L),any())).thenReturn(new StartView(ID,"f104-"+ID,"store-public","channel-public",Mode.LIVE,"PENDING",END));
        String valid="{\"purpose\":\"RESIDENCY\",\"consentAccepted\":true,\"consentVersion\":\"identity-test-v1\"}";
        mvc.perform(post(ROOT).contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isUnauthorized())
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(post(ROOT).cookie(new Cookie("SSBP_ADMIN_SESSION","session")).contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isUnauthorized());
        String body=mvc.perform(post(ROOT).header("Authorization","Bearer app").contentType(MediaType.APPLICATION_JSON).content(valid))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.status").value("PENDING")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("name","apiSecret","memberId");
    }
    @Test void clientCannotSubmitNameSuccessOrMemberBinding() throws Exception {
        for(String payload:List.of("{\"purpose\":\"RESIDENCY\",\"consentAccepted\":false}",
            "{\"purpose\":\"RESIDENCY\",\"consentAccepted\":true,\"consentVersion\":\"v1\",\"memberId\":9}",
            "{\"name\":\"untrusted-name\",\"verified\":true}")) {
            String body=mvc.perform(post(ROOT).header("Authorization","Bearer app").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain("untrusted-name");
        }
        mvc.perform(post(ROOT+"/"+ID+"/complete").header("Authorization","Bearer app").contentType(MediaType.APPLICATION_JSON).content("{\"verified\":true}"))
            .andExpect(status().isBadRequest());verifyNoInteractions(flow);
    }
    @Test void completionAndStatusAreMemberBoundNoStoreAndHaveNoBindingHttpRoute() throws Exception {
        var view=new StatusView(ID,"VERIFIED",Mode.LIVE,END,END.minusSeconds(500),false);
        when(flow.complete(7L,ID)).thenReturn(view);when(flow.status(7L,ID)).thenReturn(view);
        mvc.perform(post(ROOT+"/"+ID+"/complete").header("Authorization","Bearer app").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.data.name").doesNotExist());
        mvc.perform(get(ROOT+"/"+ID).header("Authorization","Bearer app"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(post(ROOT+"/"+ID+"/claim").header("Authorization","Bearer app").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isNotFound());
    }
    @Test void adminNameReadRequiresAdminSessionReviewAndCsrf() throws Exception {
        String path="/api/v1/admin/review/identity-verifications/"+ID+"/verified-name";
        mvc.perform(post(path).header("Authorization","Bearer app")).andExpect(status().isForbidden());
        when(sessions.touch("session")).thenReturn(Optional.of(7L));
        var account=AdminAccount.create("reviewer","unused","심사자",Set.of(AdminPermission.REVIEW));
        ReflectionTestUtils.setField(account,"id",7L);ReflectionTestUtils.setField(account,"status",AdminAccountStatus.ACTIVE);
        when(admins.findById(7L)).thenReturn(Optional.of(account));
        mvc.perform(post(path).cookie(new Cookie("SSBP_ADMIN_SESSION","session"))).andExpect(status().isForbidden());
        when(flow.verifiedName(any(),eq(ID))).thenReturn(new VerifiedName("합성사용자"));
        mvc.perform(post(path).cookie(new Cookie("SSBP_ADMIN_SESSION","session"),new Cookie("XSRF-TOKEN","csrf"))
            .header("X-XSRF-TOKEN","csrf")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.name").value("합성사용자"));
    }
    @Test void unavailableProviderReturnsRetryableGeneric503WithoutSensitiveDetails() throws Exception {
        when(flow.complete(7L,ID)).thenThrow(new com.ssafy.ssabangpalbang.global.error.BusinessException(
                com.ssafy.ssabangpalbang.global.error.ErrorCode.IDENTITY_VERIFICATION_UNAVAILABLE));
        String body=mvc.perform(post(ROOT+"/"+ID+"/complete").header("Authorization","Bearer app"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("apiSecret","합성사용자");
    }
}
