package com.ssafy.ssabangpalbang.listing;

import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.broker.service.BrokerOfficeService;
import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.when;

@org.springframework.test.context.jdbc.Sql("/bm-photo-legacy-fixture.sql")
abstract class ListingTestSupport {
    static final Instant NOW=Instant.parse("2026-10-26T04:00:00Z");
    @Autowired PropertyListingService service;
    @Autowired ListingReadinessService readiness;
    @Autowired AdminBusinessService businesses;
    @Autowired BrokerOfficeService offices;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AdminWebSessionVerifier sessions;
    final ThreadLocal<Long> actor=new ThreadLocal<>();
    long adminId,businessId,officeId,apartmentId;

    @BeforeEach void setup() {
        // Cleanup is confined to this class's disposable Testcontainers database.
        jdbc.update("DELETE FROM property_listing_audit");
        jdbc.update("DELETE FROM property_listing");
        adminId=newAdmin();actor.set(adminId);
        when(sessions.requireVerifiedAdminId()).thenAnswer(i->actor.get());
        businessId=businesses.create(new BusinessCreateRequest(UUID.randomUUID(),
                new BusinessDetails(BusinessType.REAL_ESTATE_BROKER,"가상 중개업체",null,"담당자","01012345678",null))).response().businessId();
        var b=businesses.get(businessId);
        b=businesses.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.PENDING_REVIEW,"계약 검토"));
        b=businesses.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.ACTIVE,"계약 확인"));
        var o=offices.create(new BrokerRequests.Create(UUID.randomUUID(),businessId,
                new BrokerDetails("가상 사무소","서울특별시 강남구 테스트로 1","11680-TEST-1","대표","담당","02-1234-5678",Set.of("11680")))).response();
        o=offices.changeStatus(o.officeId(),new BrokerRequests.Status(o.version(),BrokerStatus.PENDING_REVIEW,"확인 요청"));
        o=offices.review(o.officeId(),new BrokerRequests.Review(o.version(),b.version(),BrokerRequests.Decision.CONFIRM,
                "제공 자료 수동 확인",List.of("private-office-evidence"),NOW.minusSeconds(60),NOW.plusSeconds(3600),
                new BrokerRequests.Checks(true,true,true,true),"가상 확인"));
        officeId=o.officeId();apartmentId=newApartment("11680","가상 단지");
    }
    @AfterEach void clear() {actor.remove();}
    long newAdmin() {
        long id=jdbc.queryForObject("INSERT INTO admin_account(login_id,password_hash,name,status,created_at,updated_at) VALUES (?,'unused','test','ACTIVE',now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        jdbc.update("INSERT INTO admin_account_permission(admin_account_id,permission) VALUES (?,'BM')",id);return id;
    }
    long newApartment(String district,String name) {
        return jdbc.queryForObject("""
            INSERT INTO apartment(complex_code,name,address,district_code,longitude,latitude,created_at,updated_at)
            VALUES (?,?,'서울특별시 테스트로 1',?,127.0,37.5,now(),now()) RETURNING id
            """,Long.class,UUID.randomUUID().toString(),name,district);
    }
    ListingContent content(String title) {
        return new ListingContent(title,ListingContent.TradeType.SALE,new BigDecimal("84.95"),"10층/20층",
                new ListingContent.Price(new BigDecimal("900000000"),null,null),"협의 가능",LocalDate.of(2026,10,26),
                "02-1234-5678",List.of(new ListingContent.Photo("private-photo","private-rights")),"private-owner-source","제공받은 광고 정보");
    }
    ListingDetails details() {return new ListingDetails(apartmentId,content("가상 매물"));}
    ListingRequests.Create request() {return new ListingRequests.Create(UUID.randomUUID(),officeId,UUID.randomUUID().toString(),details());}
    ListingResponse pending() {
        var l=service.create(request()).response();
        return service.changeStatus(l.listingId(),new ListingRequests.Status(l.version(),ListingStatus.PENDING_REVIEW,"검수 요청"));
    }
    ListingRequests.Review review(ListingResponse l) {
        return new ListingRequests.Review(l.version(),l.businessVersion(),l.officeVersion(),l.apartment().fingerprint(),
                ListingRequests.Decision.APPROVE,new ListingRequests.Checks(true,true,true,true,true,true),
                List.of("private-listing-review"),"원본·단지·가격·사진·광고 정보 확인");
    }
    ListingResponse approved() {var l=pending();return service.review(l.listingId(),review(l));}

    @Configuration(proxyBeanMethods=false) @Profile("listing-test") @EnableAutoConfiguration
    @ComponentScan({"com.ssafy.ssabangpalbang.listing.service","com.ssafy.ssabangpalbang.business.service","com.ssafy.ssabangpalbang.broker.service"})
    @EntityScan({"com.ssafy.ssabangpalbang.listing.domain","com.ssafy.ssabangpalbang.business.domain","com.ssafy.ssabangpalbang.broker.domain",
            "com.ssafy.ssabangpalbang.apartment.domain","com.ssafy.ssabangpalbang.member","com.ssafy.ssabangpalbang.admin.domain"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.listing.repository","com.ssafy.ssabangpalbang.business.repository","com.ssafy.ssabangpalbang.broker.repository",
            "com.ssafy.ssabangpalbang.apartment.repository","com.ssafy.ssabangpalbang.member.repository","com.ssafy.ssabangpalbang.admin.repository"})
    @Import(AdminBmAccessService.class)
    static class Application {@Bean Clock clock() {return Clock.fixed(NOW,ZoneOffset.UTC);}}
}
