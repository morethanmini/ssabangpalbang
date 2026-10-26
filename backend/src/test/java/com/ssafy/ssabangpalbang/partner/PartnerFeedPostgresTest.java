package com.ssafy.ssabangpalbang.partner;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.partner.domain.PartnerStatus;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.service.PartnerFeedService;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import jakarta.persistence.*;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers @ActiveProfiles("partner-test")
@SpringBootTest(classes={PartnerTestSupport.Application.class,PartnerFeedPostgresTest.TimeConfig.class},properties={
        "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","spring.jpa.properties.hibernate.generate_statistics=true"})
class PartnerFeedPostgresTest extends PartnerTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @Autowired PartnerFeedService feed;
    @Autowired FeedClock clock;
    @Autowired ObjectMapper mapper;
    @Autowired EntityManager em;
    @Autowired EntityManagerFactory emf;
    @Autowired PlatformTransactionManager transactions;
    long apartment;
    @BeforeEach void apartment() {
        clock.at(NOW);
        apartment=jdbc.queryForObject("INSERT INTO apartment(complex_code,name,district_code,longitude,latitude,created_at,updated_at) VALUES (?,'가상 단지','11680',127,37.5,now(),now()) RETURNING id",Long.class,"feed-"+UUID.randomUUID());
    }
    PartnerFeedQuery query(){return new PartnerFeedQuery(apartment,null,null,20);}
    PartnerProfileResponse approved(BusinessType type,Set<String> regions,Instant start,Instant end) {
        businessId=newBusiness(type);activate();var c=content();
        var details=new PartnerDetails(type,regions,new PartnerContent(c.displayName(),c.introduction(),c.publicContact(),
                List.of(new PartnerContent.WorkCase("작업 사례","사례 설명","private-image","private-rights")),null,
                new PartnerContent.Contract("private-contract","v1",start,end)));
        var p=service.create(new PartnerRequests.Create(UUID.randomUUID(),businessId,details)).response();
        p=service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),PartnerStatus.PENDING_REVIEW,"검토"));
        return service.review(p.partnerId(),review(p));
    }
    PartnerProfileResponse approved(){return approved(BusinessType.MOVING_PARTNER,Set.of("11680"),NOW.minusSeconds(60),NOW.plusSeconds(3600));}

    @Test void onlyCurrentApprovedProfileIsReturnedAndPublicFeedStaysDisabled() throws Exception {
        var good=approved();long count=jdbc.queryForObject("SELECT COUNT(*) FROM partner_profile_audit",Long.class);
        var r=feed.preview(query());
        assertThat(r.mode()).isEqualTo("ADMIN_PREVIEW");assertThat(r.displayEnabled()).isFalse();
        assertThat(r.items()).extracting(PartnerFeedItem::partnerId).containsExactly(good.partnerId());
        assertThat(r.items().get(0).regionCodes()).containsExactly("11680");
        assertThat(r.items().get(0).reviewSummary().status()).isEqualTo("NONE");
        assertThat(r.items().get(0).reviewSummary().count()).isZero();assertThat(r.items().get(0).reviewSummary().averageRating()).isNull();
        assertThat(r.items().get(0).quoteGuaranteed()).isFalse();assertThat(r.items().get(0).inquiryEnabled()).isFalse();
        assertThat(mapper.writeValueAsString(r)).doesNotContain("private-","publicContact","contactPhone","businessId","createdByAdminId","materialReference","evidenceReferences");
        var disabled=feed.disabled(query());assertThat(disabled.mode()).isEqualTo("DISABLED");assertThat(disabled.items()).isEmpty();
        assertThat(disabled.hasMore()).isFalse();assertThat(disabled.nextCursor()).isNull();
        assertThat(disabled.policy().maxCount()).isNull();assertThat(disabled.policy().minRepeatMs()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM partner_profile_audit",Long.class)).isEqualTo(count);
    }
    @Test void exactDistrictAndCityCoverageMatchWithoutDuplicateRowsAndTypeFiltersApply() {
        long exact=approved().partnerId();
        long whole=approved(BusinessType.MOVING_PARTNER,Set.of("11","11680"),NOW.minusSeconds(10),NOW.plusSeconds(100)).partnerId();
        long interior=approved(BusinessType.INTERIOR_PARTNER,Set.of("11680"),NOW.minusSeconds(10),NOW.plusSeconds(100)).partnerId();
        approved(BusinessType.MOVING_PARTNER,Set.of("11710"),NOW.minusSeconds(10),NOW.plusSeconds(100));
        assertThat(feed.preview(query()).items()).extracting(PartnerFeedItem::partnerId).containsExactly(interior,whole,exact);
        assertThat(feed.preview(new PartnerFeedQuery(apartment,BusinessType.MOVING_PARTNER,null,20)).items())
                .extracting(PartnerFeedItem::partnerId).containsExactly(whole,exact);
        assertThat(feed.preview(new PartnerFeedQuery(apartment,BusinessType.INTERIOR_PARTNER,null,20)).items())
                .extracting(PartnerFeedItem::partnerId).containsExactly(interior);
    }
    @Test void contractStartIsInclusiveAndEndExclusive() {
        var p=approved(BusinessType.MOVING_PARTNER,Set.of("11"),NOW,NOW.plusSeconds(60));
        assertThat(feed.preview(query()).items()).extracting(PartnerFeedItem::partnerId).containsExactly(p.partnerId());
        clock.at(NOW.minusNanos(1000));assertThat(feed.preview(query()).items()).isEmpty();
        clock.at(NOW.plusSeconds(60));assertThat(feed.preview(query()).items()).isEmpty();
    }
    @ParameterizedTest @ValueSource(strings={"EDIT","SUSPEND","DELETE","BUSINESS_EDIT","BUSINESS_TYPE","BUSINESS_SUSPEND","BUSINESS_DELETE"})
    void currentInvalidationImmediatelyExcludesCandidate(String change) {
        var p=approved();assertThat(feed.preview(query()).items()).hasSize(1);var b=businessService.get(businessId);
        switch(change) {
            case "EDIT"->service.update(p.partnerId(),new PartnerRequests.Update(p.version(),p.details(),"자료 재확인"));
            case "SUSPEND"->service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),PartnerStatus.SUSPENDED,"중지"));
            case "DELETE"->service.delete(p.partnerId(),new PartnerRequests.Delete(p.version(),"삭제"));
            case "BUSINESS_EDIT"->businessService.update(businessId,new BusinessUpdateRequest(b.version(),businessDetails(BusinessType.MOVING_PARTNER,"변경 업체")));
            case "BUSINESS_TYPE"->businessService.update(businessId,new BusinessUpdateRequest(b.version(),businessDetails(BusinessType.INTERIOR_PARTNER,"업종 변경")));
            case "BUSINESS_SUSPEND"->businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.SUSPENDED,"중지"));
            default->businessService.delete(businessId,new BusinessDeleteRequest(b.version(),"삭제"));
        }
        assertThat(feed.preview(query()).items()).isEmpty();
    }
    @Test void emptyFilteredPageAdvancesCursorToFollowingEligibleRow() {
        long good=approved().partnerId();long bad=approved().partnerId();var p=service.get(bad);
        service.changeStatus(bad,new PartnerRequests.Status(p.version(),PartnerStatus.SUSPENDED,"중지"));
        var first=feed.preview(new PartnerFeedQuery(apartment,null,null,1));
        assertThat(first.items()).isEmpty();assertThat(first.hasMore()).isTrue();assertThat(first.nextCursor()).isEqualTo(bad);
        var second=feed.preview(new PartnerFeedQuery(apartment,null,first.nextCursor(),1));
        assertThat(second.items()).extracting(PartnerFeedItem::partnerId).containsExactly(good);
        assertThat(second.nextCursor()).isNull();assertThat(second.hasMore()).isFalse();
    }
    @Test void corruptedApprovedMaterialIsSuppressedRatherThanReturningPrivateFields() {
        var p=approved();jdbc.update("UPDATE partner_profile SET content=jsonb_set(content,'{workCases,0,rightsEvidence}','null') WHERE id=?",p.partnerId());
        assertThat(feed.preview(query()).items()).isEmpty();
    }
    @Test void managedBusinessCacheCannotHideCommittedSuspensionFromFeed() {
        approved();var outside=new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword()));
        new TransactionTemplate(transactions).execute(tx->{
            var cached=businesses.findById(businessId).orElseThrow();assertThat(cached.getStatus()).isEqualTo(BusinessStatus.ACTIVE);
            outside.update("UPDATE business_account SET status='SUSPENDED',row_version=row_version+1 WHERE id=?",businessId);
            assertThat(cached.getStatus()).isEqualTo(BusinessStatus.ACTIVE);assertThat(feed.preview(query()).items()).isEmpty();return null;
        });
    }
    @Test void scanHasConstantQueryCountRatherThanPerProfileDatabaseReads() {
        for(int i=0;i<5;i++)approved();em.clear();var stats=emf.unwrap(SessionFactory.class).getStatistics();stats.clear();
        assertThat(feed.preview(query()).items()).hasSize(5);assertThat(stats.getPrepareStatementCount()).isEqualTo(4);
    }
    @Test void missingAndNonSeoulApartmentsAreNotPretendedValidEmptyFeeds() {
        assertThatThrownBy(()->feed.disabled(new PartnerFeedQuery(Long.MAX_VALUE,null,null,20)))
                .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_NOT_FOUND));
        jdbc.update("UPDATE apartment SET district_code='26110' WHERE id=?",apartment);
        assertThatThrownBy(()->feed.preview(query())).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE));
    }
    @TestConfiguration static class TimeConfig {@Bean @Primary FeedClock feedClock(){return new FeedClock();}}
    static final class FeedClock extends Clock {
        Instant value=NOW;void at(Instant t){value=t;}
        public Instant instant(){return value;}public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
    }
}
