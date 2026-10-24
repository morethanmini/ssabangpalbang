package com.ssafy.ssabangpalbang.advertising;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.*;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.service.PresaleCampaignService;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Real BE-071 HTTP chain + actual BM account, intentionally no AdminSessionVerifier adapter.
@org.springframework.test.context.ActiveProfiles("campaign-test")
@SpringBootTest(classes=CampaignServiceTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:campaign_gate;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
@Import(AdminSecurityConfiguration.class) @AutoConfigureMockMvc
class CampaignSessionGateTest {
    static final String PATH=AdminPresaleCampaignHttpTest.PATH;
    @Autowired MockMvc mvc;
    @Autowired AdminAccountRepository accounts;
    @Autowired PresaleCampaignService service;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AdminSessionStore store;
    @MockitoBean JwtTokenProvider tokens;
    @Test void appTokenOrActorHeadersCannotAccessAdminCampaigns() throws Exception {
        when(tokens.parseAccessToken("app-token")).thenReturn(1L);
        mvc.perform(get(PATH).header("Authorization","Bearer app-token").header("X-Admin","true")
                .header("X-Actor-Id","1")).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign",Long.class)).isZero();
    }
    @Test void validBmSessionStillFailsClosedWithoutMemberActorAdapterOnEveryOperation() throws Exception {
        var account=accounts.saveAndFlush(AdminAccount.create("test-"+UUID.randomUUID(),"unused","테스트 운영자",Set.of(AdminPermission.BM)));
        when(store.touch("test-session")).thenReturn(Optional.of(account.getId()));
        Cookie session=new Cookie("SSBP_ADMIN_SESSION","test-session");
        var first=mvc.perform(get(PATH).cookie(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_SESSION_REQUIRED")).andReturn();
        Cookie xsrf=first.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        String create="{\"clientRequestId\":\""+UUID.randomUUID()+"\",\"businessId\":1,\"details\":{}}";
        var requests=List.of(
                post(PATH).content(create),
                get(PATH+"/1"),
                put(PATH+"/1").content("{\"version\":0,\"details\":{},\"reason\":\"수정\"}"),
                patch(PATH+"/1/status").content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"제출\"}"),
                post(PATH+"/1/reviews").content("""
                        {"version":0,"revision":1,"decision":"APPROVE","checks":{"contract":true,"rights":true,"source":true,"claims":true},
                        "evidenceReferences":["proof"],"reason":"검토"}
                        """),
                delete(PATH+"/1").content("{\"version\":0,\"reason\":\"삭제\"}"));
        for(var r:requests) {
            mvc.perform(r.cookie(session,xsrf).header("X-XSRF-TOKEN",xsrf.getValue())
                    .header("X-Admin","true").contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SESSION_REQUIRED"));
        }
        mvc.perform(post(PATH).cookie(session).contentType(MediaType.APPLICATION_JSON).content(create))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        List<Runnable> calls=List.of(()->service.create(new CampaignCreateRequest(UUID.randomUUID(),1L,CampaignFixtures.complete())),
                ()->service.get(1L),()->service.list(0,20),
                ()->service.update(1L,new CampaignUpdateRequest(0L,CampaignFixtures.complete(),"수정")),
                ()->service.changeStatus(1L,new CampaignStatusRequest(0L,CampaignStatus.PENDING_REVIEW,"제출")),
                ()->service.review(1L,new CampaignReviewRequest(0L,1,CampaignReviewRequest.Decision.APPROVE,
                        new CampaignReviewRequest.Checks(true,true,true,true),List.of("proof"),"확인")),
                ()->service.delete(1L,new CampaignDeleteRequest(0L,"삭제")));
        for(var call:calls) assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ADMIN_SESSION_REQUIRED));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign",Long.class)).isZero();
    }
    @Test void unrelatedAdminPermissionDoesNotGrantBmAccess() throws Exception {
        var a=accounts.saveAndFlush(AdminAccount.create("other-"+UUID.randomUUID(),"unused","다른 운영자",Set.of(AdminPermission.COMMUNITY)));
        when(store.touch("community-session")).thenReturn(Optional.of(a.getId()));
        mvc.perform(get(PATH).cookie(new Cookie("SSBP_ADMIN_SESSION","community-session")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }
}
