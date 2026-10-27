package com.ssafy.ssabangpalbang.partner;

import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.business.repository.BusinessPartnerRepository;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.service.*;
import org.junit.jupiter.api.*;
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
abstract class PartnerTestSupport {
    static final Instant NOW=Instant.parse("2026-10-26T03:00:00Z");
    @Autowired PartnerProfileService service;
    @Autowired PartnerReadinessService readiness;
    @Autowired AdminBusinessService businessService;
    @Autowired BusinessPartnerRepository businesses;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AdminWebSessionVerifier sessions;
    final ThreadLocal<Long> actor=new ThreadLocal<>();
    long adminId,businessId;
    @BeforeEach void setup() {
        // Only this class's isolated Testcontainers database; never production cleanup code.
        jdbc.update("DELETE FROM partner_profile_audit");
        jdbc.update("DELETE FROM partner_profile_region");
        jdbc.update("DELETE FROM partner_profile");
        adminId=newAdmin();actor.set(adminId);
        when(sessions.requireVerifiedAdminId()).thenAnswer(i->actor.get());
        businessId=newBusiness(BusinessType.MOVING_PARTNER);
    }
    @AfterEach void clear() {actor.remove();}
    long newAdmin() {
        long id=jdbc.queryForObject("INSERT INTO admin_account(login_id,password_hash,name,status,created_at,updated_at) VALUES (?,'unused','test','ACTIVE',now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        jdbc.update("INSERT INTO admin_account_permission(admin_account_id,permission) VALUES (?,'BM')",id);return id;
    }
    long newBusiness(BusinessType type) {return businessService.create(new BusinessCreateRequest(UUID.randomUUID(),businessDetails(type,"가상 제휴업체"))).response().businessId();}
    BusinessDetails businessDetails(BusinessType type,String name) {return new BusinessDetails(type,name,null,"내부 담당","01012345678",null);}
    PartnerContent content() {return new PartnerContent("가상 이사 서비스","서비스 소개\n방문 견적 필요","02-1234-5678",List.of(),null,
            new PartnerContent.Contract("private-contract","v1",NOW.minusSeconds(3600),NOW.plusSeconds(3600)));}
    PartnerDetails details() {return new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11680"),content());}
    PartnerRequests.Create request() {return new PartnerRequests.Create(UUID.randomUUID(),businessId,details());}
    void activate() {
        var b=businessService.get(businessId);b=businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.PENDING_REVIEW,"계약 검토"));
        businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.ACTIVE,"계약 확인"));
    }
    PartnerProfileResponse pending() {
        activate();var p=service.create(request()).response();
        return service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),com.ssafy.ssabangpalbang.partner.domain.PartnerStatus.PENDING_REVIEW,"검토 제출"));
    }
    PartnerRequests.Review review(PartnerProfileResponse p) {
        return new PartnerRequests.Review(p.version(),businessService.get(businessId).version(),PartnerRequests.Decision.APPROVE,
                new PartnerRequests.Checks(true,true,true,true),List.of("private-review-reference"),"계약·소재·연락처·가격 안내 확인");
    }
    @Configuration(proxyBeanMethods=false) @Profile("partner-test") @EnableAutoConfiguration
    @ComponentScan({"com.ssafy.ssabangpalbang.partner.service","com.ssafy.ssabangpalbang.business.service"})
    @EntityScan({"com.ssafy.ssabangpalbang.partner.domain","com.ssafy.ssabangpalbang.business.domain","com.ssafy.ssabangpalbang.admin.domain"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.partner.repository","com.ssafy.ssabangpalbang.business.repository","com.ssafy.ssabangpalbang.admin.repository"})
    @Import(AdminBmAccessService.class)
    static class Application {@Bean Clock clock() {return Clock.fixed(NOW,ZoneOffset.UTC);}}
}
