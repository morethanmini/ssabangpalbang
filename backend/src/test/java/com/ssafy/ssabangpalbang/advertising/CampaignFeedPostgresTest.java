package com.ssafy.ssabangpalbang.advertising;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.advertising.domain.*;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignResponse;
import com.ssafy.ssabangpalbang.advertising.service.CampaignFeedService;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.*;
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
import org.springframework.test.context.*;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import java.time.*;
import java.util.*;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers @ActiveProfiles("campaign-test") @Transactional
@SpringBootTest(classes={CampaignServiceTestSupport.TestApplication.class,CampaignFeedPostgresTest.TimeConfig.class},properties={
        "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","spring.jpa.properties.hibernate.generate_statistics=true"})
class CampaignFeedPostgresTest extends CampaignServiceTestSupport {
    @Container static final PostgreSQLContainer<?> POSTGRES=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",POSTGRES::getJdbcUrl);p.add("spring.datasource.username",POSTGRES::getUsername);
        p.add("spring.datasource.password",POSTGRES::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @Autowired CampaignFeedService feed;
    @Autowired ObjectMapper mapper;
    @Autowired FeedClock feedClock;
    @Autowired EntityManager em;
    @Autowired EntityManagerFactory emf;
    @BeforeEach void active() { feedClock.at(CampaignFixtures.NOW);activateBusiness(); }
    CampaignFeedQuery query() { return new CampaignFeedQuery(CampaignPlacement.MAP,126.9,37.4,127.1,37.6,null,20); }
    CampaignResponse approved(Consumer<CampaignFixtures.Builder> change) {
        var d=CampaignFixtures.details(b->{b.startsAt=CampaignFixtures.NOW.minusSeconds(60);change.accept(b);});
        var c=service.create(new CampaignCreateRequest(UUID.randomUUID(),businessId,d)).response();
        c=service.changeStatus(c.campaignId(),new CampaignStatusRequest(c.version(),CampaignStatus.PENDING_REVIEW,"검토"));
        return service.review(c.campaignId(),review(c));
    }
    @Test void previewIsSanitizedAndDoesNotPublishOrWriteAudit() throws Exception {
        var c=approved(b->{});long auditBefore=audits(c.campaignId());
        var result=feed.preview(query());
        assertThat(result.mode()).isEqualTo("ADMIN_PREVIEW");assertThat(result.displayEnabled()).isFalse();
        assertThat(result.asOf()).isEqualTo(CampaignFixtures.NOW);assertThat(result.items()).hasSize(1);
        var item=result.items().get(0);
        assertThat(item.campaignId()).isEqualTo(c.campaignId());assertThat(item.id()).isEqualTo("presale-"+c.campaignId());
        assertThat(item.advertiserName()).isEqualTo("테스트 광고주");assertThat(item.title()).isEqualTo("분양 안내");
        assertThat(item.category()).isEqualTo("PRESALE");assertThat(item.campaignType()).isEqualTo(CampaignType.PRESALE);
        assertThat(item.placements()).containsExactly("map");assertThat(item.regionCodes()).containsExactly("11680");
        assertThat(item.location().longitude()).isEqualTo(127.0);assertThat(item.location().latitude()).isEqualTo(37.5);
        assertThat(result.policy().maxCount()).isNull();assertThat(result.policy().minRepeatMs()).isNull();assertThat(result.policy().listGap()).isNull();
        assertThat(mapper.writeValueAsString(result)).doesNotContain("contract-1","rights-evidence-1","creative-1",
                "internal@example.com","010-9999-8888","내부 계약 담당자","budgetWon","createdByAdminId","requestFingerprint","clientRequestId");
        assertThat(audits(c.campaignId())).isEqualTo(auditBefore);assertThat(service.get(c.campaignId()).externalDisplayEnabled()).isFalse();
    }
    @Test void appFeedNeverReturnsCandidatesEvenWhenPreviewHasData() {
        approved(b->{});assertThat(feed.preview(query()).items()).hasSize(1);
        var result=feed.disabled(query());assertThat(result.items()).isEmpty();assertThat(result.mode()).isEqualTo("DISABLED");
        assertThat(result.hasMore()).isFalse();assertThat(result.nextCursor()).isNull();assertThat(result.displayEnabled()).isFalse();
    }
    @ParameterizedTest @ValueSource(strings={"BEFORE","START","END_MINUS","END"})
    void startIsInclusiveAndEndIsExclusive(String boundary) {
        var c=approved(b->b.startsAt=CampaignFixtures.START);
        feedClock.at(switch(boundary) {case "BEFORE"->CampaignFixtures.START.minusNanos(1000);case "START"->CampaignFixtures.START;
            case "END_MINUS"->CampaignFixtures.END.minusNanos(1000);default->CampaignFixtures.END;});
        assertThat(feed.preview(query()).items()).hasSize(Set.of("START","END_MINUS").contains(boundary)?1:0);
        assertThat(service.get(c.campaignId()).status()).isEqualTo(CampaignStatus.APPROVED);
    }
    @Test void viewportIncludesEdgesButRejectsOutsideAndWrongPlacement() {
        long edge=approved(b->{b.latitude=37.4;b.longitude=127.1;}).campaignId();
        approved(b->b.longitude=127.11);approved(b->b.placements=Set.of(CampaignPlacement.LIST));
        assertThat(feed.preview(query()).items()).extracting(x->x.campaignId()).containsExactly(edge);
        var list=new CampaignFeedQuery(CampaignPlacement.LIST,126.9,37.4,127.1,37.6,null,20);
        assertThat(feed.preview(list).items()).hasSize(1);
    }
    @Test void onlyApprovedCurrentRevisionIsReturned() {
        var good=approved(b->{});service.create(request());
        var pending=service.create(request()).response();service.changeStatus(pending.campaignId(),new CampaignStatusRequest(pending.version(),CampaignStatus.PENDING_REVIEW,"검토"));
        var paused=approved(b->{});service.changeStatus(paused.campaignId(),new CampaignStatusRequest(paused.version(),CampaignStatus.SUSPENDED,"중지"));
        var edited=approved(b->{});service.update(edited.campaignId(),new CampaignUpdateRequest(edited.version(),CampaignFixtures.complete(),"수정"));
        var deleted=approved(b->{});service.delete(deleted.campaignId(),new CampaignDeleteRequest(deleted.version(),"삭제"));
        assertThat(feed.preview(query()).items()).extracting(x->x.campaignId()).containsExactly(good.campaignId());
    }
    @ParameterizedTest @ValueSource(strings={"SUSPENDED","DELETED","TYPE"})
    void liveBusinessChangeRemovesExistingApprovedCampaign(String change) {
        approved(b->{});assertThat(feed.preview(query()).items()).hasSize(1);
        var b=businessService.get(businessId);
        switch(change) {
            case "SUSPENDED"->businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.SUSPENDED,"중지"));
            case "DELETED"->businessService.delete(businessId,new BusinessDeleteRequest(b.version(),"삭제"));
            default->businessService.update(businessId,new BusinessUpdateRequest(b.version(),new BusinessDetails(BusinessType.MOVING_PARTNER,"이사 업체",null,"담당","01012345678",null)));
        }
        assertThat(feed.preview(query()).items()).isEmpty();
    }
    @Test void corruptedApprovedSeoulCodeAndEvidenceAreNotReturned() {
        var c=approved(b->{});
        jdbc.update("UPDATE presale_campaign_revision SET details=jsonb_set(details,'{regionCode}','\"11999\"') WHERE campaign_id=?",c.campaignId());
        em.clear();assertThat(feed.preview(query()).items()).isEmpty();
        jdbc.update("UPDATE presale_campaign_revision SET details=jsonb_set(details,'{regionCode}','\"11\"') WHERE campaign_id=?",c.campaignId());
        em.clear();assertThat(feed.preview(query()).items()).hasSize(1);
        jdbc.update("UPDATE presale_campaign_revision SET details=jsonb_set(details,'{material,rightsEvidence}','null') WHERE campaign_id=?",c.campaignId());
        em.clear();assertThat(feed.preview(query()).items()).isEmpty();
    }
    @Test void cursorAdvancesPastFilteredEmptyPageWithoutSkippingFollowingCandidate() {
        long first=approved(b->{}).campaignId();long filtered=approved(b->b.longitude=130.0).campaignId();
        var q=new CampaignFeedQuery(CampaignPlacement.MAP,126.9,37.4,127.1,37.6,null,1);
        var page=feed.preview(q);assertThat(page.items()).isEmpty();assertThat(page.hasMore()).isTrue();assertThat(page.nextCursor()).isEqualTo(filtered);
        var next=feed.preview(new CampaignFeedQuery(q.placement(),q.west(),q.south(),q.east(),q.north(),page.nextCursor(),1));
        assertThat(next.items()).extracting(x->x.campaignId()).containsExactly(first);
        assertThat(next.hasMore()).isFalse();assertThat(next.nextCursor()).isNull();
    }
    @Test void queryCountDoesNotGrowWithCandidateCount() {
        for(int i=0;i<5;i++)approved(b->{});
        em.flush();em.clear();var stats=emf.unwrap(SessionFactory.class).getStatistics();stats.clear();
        assertThat(feed.preview(query()).items()).hasSize(5);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(3); // two live admin checks + one joined candidate read
    }
    @Test void rejectsMalformedInputsEvenForDisabledFeed() {
        for(var q:List.of(new CampaignFeedQuery(null,126.9,37.4,127.1,37.6,null,20),
                new CampaignFeedQuery(CampaignPlacement.DETAIL,126.9,37.4,127.1,37.6,null,20),
                new CampaignFeedQuery(CampaignPlacement.MAP,Double.NaN,37.4,127.1,37.6,null,20),
                new CampaignFeedQuery(CampaignPlacement.MAP,127.1,37.4,127.1,37.6,null,20),
                new CampaignFeedQuery(CampaignPlacement.MAP,126.9,37.4,127.1,37.6,0L,20),
                new CampaignFeedQuery(CampaignPlacement.MAP,126.9,37.4,127.1,37.6,null,101))) {
            assertThatThrownBy(()->feed.disabled(q)).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE));
        }
    }
    @TestConfiguration static class TimeConfig { @Bean @Primary FeedClock feedClock() {return new FeedClock();} }
    static final class FeedClock extends Clock {
        private Instant now=CampaignFixtures.NOW;void at(Instant time){now=time;}
        public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return Clock.fixed(now,zone);}public Instant instant(){return now;}
    }
}
