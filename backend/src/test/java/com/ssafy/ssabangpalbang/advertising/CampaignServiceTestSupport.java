package com.ssafy.ssabangpalbang.advertising;

import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignResponse;
import com.ssafy.ssabangpalbang.advertising.service.PresaleCampaignService;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.when;

@org.springframework.test.context.jdbc.Sql("/bm-photo-legacy-fixture.sql")
abstract class CampaignServiceTestSupport {
    @Autowired PresaleCampaignService service;
    @Autowired AdminBusinessService businessService;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AdminWebSessionVerifier sessions;
    @MockitoBean JwtTokenProvider tokens;
    final ThreadLocal<Long> actor = new ThreadLocal<>();
    long adminId;
    long businessId;

    @BeforeEach void setupCampaign() {
        adminId = newAdmin();
        actor.set(adminId);
        when(sessions.requireVerifiedAdminId()).thenAnswer(ignored -> actor.get());
        businessId = newBusiness(BusinessType.DEVELOPER_ADVERTISER);
    }
    @AfterEach void clearActor() { actor.remove(); }
    long newAdmin() {
        String unique = UUID.randomUUID().toString();
        long id = members.saveAndFlush(new Member(unique+"@example.com","unused",unique)).getId();
        jdbc.update("INSERT INTO admin_account(id,login_id,password_hash,name,status,created_at,updated_at) VALUES (?,?,\'unused\',\'test\',\'ACTIVE\',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,unique);
        jdbc.update("INSERT INTO admin_account_permission(admin_account_id,permission) VALUES (?,\'BM\')",id);
        return id;
    }
    long newBusiness(BusinessType type) {
        return businessService.create(new BusinessCreateRequest(UUID.randomUUID(),
                new BusinessDetails(type,"테스트 광고주",null,"내부 계약 담당자","010-9999-8888","internal@example.com")))
                .response().businessId();
    }
    void activateBusiness() {
        var b = businessService.get(businessId);
        b = businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.PENDING_REVIEW,"계약 검토"));
        businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.ACTIVE,"계약 확인"));
    }
    CampaignCreateRequest request() {
        return new CampaignCreateRequest(UUID.randomUUID(),businessId,CampaignFixtures.complete());
    }
    CampaignResponse pending() {
        activateBusiness();
        var c = service.create(request()).response();
        return service.changeStatus(c.campaignId(),new CampaignStatusRequest(c.version(),CampaignStatus.PENDING_REVIEW,"검토 제출"));
    }
    CampaignReviewRequest review(CampaignResponse c) {
        return new CampaignReviewRequest(c.version(),c.revision(),CampaignReviewRequest.Decision.APPROVE,
                new CampaignReviewRequest.Checks(true,true,true,true),List.of("review-evidence-1"),"근거 확인");
    }
    long audits(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_audit WHERE campaign_id=?",Long.class,id);
    }
    @Configuration(proxyBeanMethods=false)
    @Profile("campaign-test")
    @EnableAutoConfiguration
    @ComponentScan({"com.ssafy.ssabangpalbang.advertising.service","com.ssafy.ssabangpalbang.advertising.controller",
            "com.ssafy.ssabangpalbang.business.service"})
    @EntityScan({"com.ssafy.ssabangpalbang.advertising.domain","com.ssafy.ssabangpalbang.business.domain",
            "com.ssafy.ssabangpalbang.member","com.ssafy.ssabangpalbang.admin.domain"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.advertising.repository","com.ssafy.ssabangpalbang.business.repository",
            "com.ssafy.ssabangpalbang.member.repository","com.ssafy.ssabangpalbang.admin.repository"})
    @Import({AdminBmAccessService.class, com.ssafy.ssabangpalbang.admin.security.SecurityContextAdminWebSessionVerifier.class,AuthSecurityConfiguration.class,GlobalExceptionHandler.class})
    static class TestApplication {
        @Bean Clock clock() { return Clock.fixed(CampaignFixtures.NOW,ZoneOffset.UTC); }
    }
}
