package com.ssafy.ssabangpalbang.broker;

import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.broker.service.*;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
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

abstract class BrokerTestSupport {
    static final Instant NOW=Instant.parse("2026-10-26T03:00:00Z");
    @Autowired BrokerOfficeService service;
    @Autowired BrokerReadinessService readiness;
    @Autowired AdminBusinessService businessService;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AdminWebSessionVerifier sessions;
    final ThreadLocal<Long> actor=new ThreadLocal<>();
    long adminId,businessId;
    @BeforeEach void setup() {
        adminId=newAdmin();grant(adminId);actor.set(adminId);
        when(sessions.requireVerifiedAdminId()).thenAnswer(i->actor.get());
        businessId=businessService.create(new BusinessCreateRequest(UUID.randomUUID(),businessDetails("가상 중개업체"))).response().businessId();
    }
    @AfterEach void clear() {actor.remove();}
    long newAdmin() {
        return jdbc.queryForObject("INSERT INTO admin_account(login_id,password_hash,name,status,created_at,updated_at) VALUES (?,'unused','test','ACTIVE',now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
    }
    void grant(long id) {jdbc.update("INSERT INTO admin_account_permission(admin_account_id,permission) VALUES (?,'BM')",id);}
    BusinessDetails businessDetails(String name) {return new BusinessDetails(BusinessType.REAL_ESTATE_BROKER,name,null,"담당자","01012345678",null);}
    BrokerDetails details() {return new BrokerDetails("가상 공인중개사사무소","서울특별시 강남구 테스트로 1","11680-2026-TEST","가상 대표","가상 담당","02-1234-5678",Set.of("11680"));}
    BrokerRequests.Create request() {return new BrokerRequests.Create(UUID.randomUUID(),businessId,details());}
    void activate() {
        var b=businessService.get(businessId);
        b=businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.PENDING_REVIEW,"계약 검토"));
        businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.ACTIVE,"계약 확인"));
    }
    BrokerOfficeResponse pending() {
        activate();var c=service.create(request()).response();
        return service.changeStatus(c.officeId(),new BrokerRequests.Status(c.version(),com.ssafy.ssabangpalbang.broker.domain.BrokerStatus.PENDING_REVIEW,"검토 제출"));
    }
    BrokerRequests.Review review(BrokerOfficeResponse c) {
        return new BrokerRequests.Review(c.version(),businessService.get(businessId).version(),BrokerRequests.Decision.CONFIRM,
                "관리자 직접 확인",List.of("private-evidence-test"),NOW.minusSeconds(60),null,
                new BrokerRequests.Checks(true,true,true,true),"등록 및 영업상태 확인");
    }
    @Configuration(proxyBeanMethods=false) @Profile("broker-test") @EnableAutoConfiguration
    @ComponentScan({"com.ssafy.ssabangpalbang.broker.service","com.ssafy.ssabangpalbang.business.service"})
    @EntityScan({"com.ssafy.ssabangpalbang.broker.domain","com.ssafy.ssabangpalbang.business.domain","com.ssafy.ssabangpalbang.admin.domain"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.broker.repository","com.ssafy.ssabangpalbang.business.repository","com.ssafy.ssabangpalbang.admin.repository"})
    @Import({AdminBmAccessService.class,GlobalExceptionHandler.class})
    static class Application {@Bean Clock clock() {return Clock.fixed(NOW,ZoneOffset.UTC);}}
}
