package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.controller.AdminAuthController;
import com.ssafy.ssabangpalbang.admin.domain.*;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.*;
import com.ssafy.ssabangpalbang.admin.service.*;
import com.ssafy.ssabangpalbang.advertising.domain.*;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("bm-admin-integration-test")
@AutoConfigureMockMvc
@org.springframework.test.context.jdbc.Sql("/bm-photo-legacy-fixture.sql")
abstract class BmAdminIntegrationTestSupport {
    static final String PASSWORD="isolated-test-password";
    static final String BUSINESSES="/api/v1/admin/bm/businesses";
    static final String CAMPAIGNS="/api/v1/admin/bm/presale-campaigns";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminAccountRepository accounts;
    @Autowired PasswordEncoder passwords;
    @Autowired MutableClock clock;
    @MockitoBean StringRedisTemplate redis;
    @MockitoBean JwtTokenProvider appTokens;
    long adminId;

    @BeforeEach void setupRedisIoOnly() { clock.reset();new InMemoryRedisFixture(redis,clock).install(); }
    AdminAccount newAccount(AdminPermission permission) {
        return accounts.saveAndFlush(AdminAccount.create("test-"+UUID.randomUUID(),passwords.encode(PASSWORD),"가상 관리자",Set.of(permission)));
    }
    AdminCookies loginBm() throws Exception {
        var account=newAccount(AdminPermission.BM);adminId=account.getId();return login(account.getLoginId(),PASSWORD);
    }
    record AdminCookies(Cookie session,Cookie csrf) {}
    AdminCookies login(String loginId,String password) throws Exception {
        var result=mvc.perform(post("/api/v1/admin/auth/login").secure(true).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.createObjectNode().put("loginId",loginId).put("password",password).toString()))
                .andExpect(status().isOk()).andReturn();
        Cookie session=result.getResponse().getCookie("SSBP_ADMIN_SESSION");
        assertThat(session).isNotNull();assertThat(session.isHttpOnly()).isTrue();assertThat(session.getSecure()).isTrue();
        assertThat(session.getPath()).isEqualTo("/api/v1/admin");
        assertThat(result.getResponse().getHeaders("Set-Cookie").stream().anyMatch(h->h.startsWith("SSBP_ADMIN_SESSION=")&&h.contains("SameSite=Strict"))).isTrue();
        var me=mvc.perform(get("/api/v1/admin/auth/me").secure(true).cookie(session)).andExpect(status().isOk()).andReturn();
        Cookie csrf=me.getResponse().getCookie("XSRF-TOKEN");
        if(csrf==null)csrf=result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(csrf).isNotNull();assertThat(csrf.getSecure()).isTrue();
        return new AdminCookies(session,csrf);
    }
    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request,AdminCookies c) {
        return request.secure(true).cookie(c.session(),c.csrf()).header("X-XSRF-TOKEN",c.csrf().getValue()).contentType(MediaType.APPLICATION_JSON);
    }
    JsonNode data(MvcResult result) throws Exception { return mapper.readTree(result.getResponse().getContentAsString()).path("data"); }
    long count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class); }
    ObjectNode businessRequest() {
        var request=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString());
        request.set("details",mapper.createObjectNode().put("businessType","MOVING_PARTNER").put("businessName","가상 업체")
                .put("contactName","담당자").put("contactPhone","01012345678"));return request;
    }
    void businessState(AdminCookies c,long id,long version,String target) throws Exception {
        mvc.perform(write(patch(BUSINESSES+"/"+id+"/status"),c).content(mapper.createObjectNode().put("version",version)
                .put("status",target).put("reason","가상 계약 검토").toString())).andExpect(status().isOk());
    }
    CampaignDetails completeCampaign() {
        return new CampaignDetails(CampaignType.PRESALE,"서울 가상 분양","서울특별시 강남구 테스트로 1",37.5,127.0,"11680",
                Set.of(CampaignPlacement.MAP),"가상 분양 안내","공식 공고 확인","https://example.com/test","02-1234-5678",
                new CampaignDetails.Supply(100,10,LocalDate.of(2026,10,20),"supply-test"),
                new CampaignDetails.Price(new BigDecimal("500000000"),new BigDecimal("700000000"),"84㎡ 공급 범위",LocalDate.of(2026,10,20),"price-test"),
                new CampaignDetails.Material("material-test","rights-test"),
                new CampaignDetails.Contract("contract-test","v1",Instant.parse("2026-10-01T00:00:00Z"),Instant.parse("2026-12-01T00:00:00Z")),
                Instant.parse("2026-11-01T01:00:00Z"),Instant.parse("2026-11-10T01:00:00Z"),null);
    }

    @Configuration(proxyBeanMethods=false) @Profile("bm-admin-integration-test") @EnableAutoConfiguration
    @ComponentScan({"com.ssafy.ssabangpalbang.business.service","com.ssafy.ssabangpalbang.business.controller",
            "com.ssafy.ssabangpalbang.partner.service","com.ssafy.ssabangpalbang.partner.controller",
            "com.ssafy.ssabangpalbang.broker.service","com.ssafy.ssabangpalbang.broker.controller",
            "com.ssafy.ssabangpalbang.listing.service","com.ssafy.ssabangpalbang.listing.controller",
            "com.ssafy.ssabangpalbang.advertising.service","com.ssafy.ssabangpalbang.advertising.controller"})
    @EntityScan({"com.ssafy.ssabangpalbang.business.domain","com.ssafy.ssabangpalbang.advertising.domain",
            "com.ssafy.ssabangpalbang.partner.domain",
            "com.ssafy.ssabangpalbang.broker.domain",
            "com.ssafy.ssabangpalbang.listing.domain","com.ssafy.ssabangpalbang.apartment.domain",
            "com.ssafy.ssabangpalbang.admin.domain","com.ssafy.ssabangpalbang.member"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.business.repository","com.ssafy.ssabangpalbang.advertising.repository",
            "com.ssafy.ssabangpalbang.partner.repository",
            "com.ssafy.ssabangpalbang.broker.repository",
            "com.ssafy.ssabangpalbang.listing.repository","com.ssafy.ssabangpalbang.apartment.repository",
            "com.ssafy.ssabangpalbang.admin.repository","com.ssafy.ssabangpalbang.member.repository"})
    @Import({AdminAuthController.class,AdminAuthService.class,AdminSessionStore.class,AdminLoginFailureStore.class,
            SecurityContextAdminWebSessionVerifier.class,AdminBmAccessService.class,AuthSecurityConfiguration.class,
            AdminSecurityConfiguration.class,GlobalExceptionHandler.class})
    static class TestApplication {
        @Bean MutableClock clock() { return new MutableClock(); }
        @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
    }
}
