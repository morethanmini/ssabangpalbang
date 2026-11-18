package com.ssafy.ssabangpalbang.partner;

import com.ssafy.ssabangpalbang.partner.domain.PartnerStatus;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers @ActiveProfiles("partner-test")
@SpringBootTest(classes=PartnerTestSupport.Application.class,properties={"spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
class PartnerProfilePostgresTest extends PartnerTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @Autowired PlatformTransactionManager transactions;
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @Test void migrationsPreserveAppliedHistoryAndCoexistWithContentReport() {
        assertThat(jdbc.queryForObject("SELECT script FROM flyway_schema_history WHERE version='57' AND success",String.class))
                .isEqualTo("V57__create_content_report.sql");
        assertThat(jdbc.queryForObject("SELECT script FROM flyway_schema_history WHERE version='58' AND success",String.class))
                .isEqualTo("V58__add_partner_profile.sql");
        assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='51' AND success",Integer.class))
                .isEqualTo(415702483);
        assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='52' AND success",Integer.class))
                .isEqualTo(1869457710);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='53'",Long.class)).isZero();
    }
    @Test void draftReplayUnknownPriceAndNoReviewsAreHonest() {
        var r=request();var first=service.create(r);var replay=service.create(r);
        assertThat(replay.alreadyCreated()).isTrue();assertThat(replay.response()).isEqualTo(first.response());
        assertThat(first.response().status()).isEqualTo(PartnerStatus.DRAFT);
        assertThat(first.response().details().content().priceGuidance().mode()).isEqualTo(PartnerContent.PriceMode.UNKNOWN);
        assertThat(first.response().quoteGuaranteed()).isFalse();assertThat(first.response().reviewSummary().status()).isEqualTo("NONE");
        assertThat(first.response().reviewSummary().count()).isZero();assertThat(first.response().reviewSummary().averageRating()).isNull();
        assertThat(first.response().externalDisplayEnabled()).isFalse();assertThat(first.response().inquiryEnabled()).isFalse();
        assertThat(service.audits(first.response().partnerId(),0,20).items()).hasSize(1);
    }
    @Test void approvalIsInternalAndSamePayloadEditRevokesItWithAudit() {
        var p=pending();p=service.review(p.partnerId(),review(p));assertThat(p.readiness().candidateEligible()).isTrue();
        p=service.update(p.partnerId(),new PartnerRequests.Update(p.version(),details(),"정보 재확인 저장"));
        assertThat(p.status()).isEqualTo(PartnerStatus.DRAFT);assertThat(p.readiness().candidateEligible()).isFalse();
        long v=p.version();p=service.update(p.partnerId(),new PartnerRequests.Update(v,details(),"무변경 초안 저장"));
        assertThat(p.version()).isEqualTo(v+1);assertThat(service.audits(p.partnerId(),0,20).items()).hasSize(5);
        assertThat(service.audits(p.partnerId(),0,20).items()).anySatisfy(a->{assertThat(a.review()).isNotNull();assertThat(a.review().evidenceReferences()).containsExactly("private-review-reference");});
    }
    @Test void correctionRejectionResubmitSuspendAndExpireNeedReviewAgain() {
        var p=pending();var r=review(p);
        p=service.review(p.partnerId(),new PartnerRequests.Review(r.version(),r.businessVersion(),PartnerRequests.Decision.NEEDS_CORRECTION,null,r.evidenceReferences(),"자료 보완"));
        assertThat(p.status()).isEqualTo(PartnerStatus.NEEDS_CORRECTION);
        p=service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),PartnerStatus.PENDING_REVIEW,"보완 재제출"));r=review(p);
        p=service.review(p.partnerId(),new PartnerRequests.Review(r.version(),r.businessVersion(),PartnerRequests.Decision.REJECT,null,r.evidenceReferences(),"반려"));
        assertThat(p.status()).isEqualTo(PartnerStatus.REJECTED);
        p=service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),PartnerStatus.PENDING_REVIEW,"재검토"));p=service.review(p.partnerId(),review(p));
        for(PartnerStatus target:List.of(PartnerStatus.SUSPENDED,PartnerStatus.EXPIRED)) {
            p=service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),target,"운영 중단"));assertThat(readiness.assess(p.partnerId()).candidateEligible()).isFalse();
            p=service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),PartnerStatus.PENDING_REVIEW,"재검토"));p=service.review(p.partnerId(),review(p));
        }
    }
    @Test void commonBusinessEditTypeChangeAndDeletionInvalidateCandidate() {
        var p=pending();p=service.review(p.partnerId(),review(p));var b=businessService.get(businessId);
        businessService.update(businessId,new BusinessUpdateRequest(b.version(),businessDetails(BusinessType.MOVING_PARTNER,"변경된 업체")));
        assertThat(readiness.assess(p.partnerId()).blockers()).contains("BUSINESS_CHANGED");
        b=businessService.get(businessId);businessService.update(businessId,new BusinessUpdateRequest(b.version(),businessDetails(BusinessType.INTERIOR_PARTNER,"업종 변경")));
        assertThat(service.get(p.partnerId()).readiness().blockers()).contains("BUSINESS_INELIGIBLE");
        b=businessService.get(businessId);businessService.delete(businessId,new BusinessDeleteRequest(b.version(),"계약 종료"));
        assertThat(readiness.assess(p.partnerId()).candidateEligible()).isFalse();
    }
    @Test void cachedBusinessCannotHideCommittedSuspensionFromCandidateGuard() {
        var p=pending();var active=service.review(p.partnerId(),review(p));
        var outside=new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword()));
        new TransactionTemplate(transactions).execute(tx->{
            var cached=businesses.findById(businessId).orElseThrow();assertThat(cached.getStatus()).isEqualTo(BusinessStatus.ACTIVE);
            outside.update("UPDATE business_account SET status='SUSPENDED',row_version=row_version+1 WHERE id=?",businessId);
            assertThat(cached.getStatus()).isEqualTo(BusinessStatus.ACTIVE);
            assertThat(readiness.assess(active.partnerId()).blockers()).contains("BUSINESS_INELIGIBLE");return null;
        });
    }
    @Test void typeRegionFiltersAreAccurateAndPagesDoNotDuplicateProfiles() {
        var first=service.create(request()).response();
        var all=new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11"),content());
        long secondBusiness=newBusiness(BusinessType.MOVING_PARTNER);long second=service.create(new PartnerRequests.Create(UUID.randomUUID(),secondBusiness,all)).response().partnerId();
        long interior=newBusiness(BusinessType.INTERIOR_PARTNER);
        service.create(new PartnerRequests.Create(UUID.randomUUID(),interior,new PartnerDetails(BusinessType.INTERIOR_PARTNER,Set.of("11680","11710"),content())));
        assertThat(service.list(BusinessType.MOVING_PARTNER,"11710",0,100).items()).extracting(PartnerProfileResponse::partnerId).containsExactly(second);
        assertThat(service.list(BusinessType.MOVING_PARTNER,"11680",0,100).items()).extracting(PartnerProfileResponse::partnerId).containsExactly(second,first.partnerId());
        assertThat(service.list(BusinessType.INTERIOR_PARTNER,"11",0,100).items()).hasSize(1);
        var page0=service.list(null,"11",0,1);var page1=service.list(null,"11",1,1);
        assertThat(page0.totalElements()).isEqualTo(3);assertThat(page0.hasNext()).isTrue();
        assertThat(page0.items().get(0).partnerId()).isNotEqualTo(page1.items().get(0).partnerId());
    }
    @Test void priceAndRightsBoundariesAndBadTypesAreRejected() {
        var c=content();var contract=c.contract();
        for(var bad:List.of(
                new PartnerContent.PriceGuidance(PartnerContent.PriceMode.RANGE,new BigDecimal("200"),new BigDecimal("100"),"기준",LocalDate.of(2026,10,26),"출처"),
                new PartnerContent.PriceGuidance(PartnerContent.PriceMode.FROM,new BigDecimal("100.5"),null,"기준",LocalDate.of(2026,10,26),"출처"),
                new PartnerContent.PriceGuidance(PartnerContent.PriceMode.FROM,new BigDecimal("100"),null,null,LocalDate.of(2026,10,26),"출처"),
                new PartnerContent.PriceGuidance(PartnerContent.PriceMode.FROM,new BigDecimal("100"),null,"기준",LocalDate.of(2026,10,27),"출처"))) {
            var d=new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11680"),new PartnerContent(c.displayName(),c.introduction(),c.publicContact(),List.of(),bad,contract));
            fail(()->service.create(new PartnerRequests.Create(UUID.randomUUID(),businessId,d)),ErrorCode.INVALID_INPUT_VALUE);
        }
        var missingRights=new PartnerContent(c.displayName(),c.introduction(),c.publicContact(),List.of(new PartnerContent.WorkCase("사례","설명","private-image",null)),null,contract);
        fail(()->service.create(new PartnerRequests.Create(UUID.randomUUID(),businessId,new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11680"),missingRights))),ErrorCode.INVALID_INPUT_VALUE);
        fail(()->service.create(new PartnerRequests.Create(UUID.randomUUID(),businessId,new PartnerDetails(BusinessType.REAL_ESTATE_BROKER,Set.of("11680"),c))),ErrorCode.INVALID_INPUT_VALUE);
        fail(()->service.list(null,"26",0,20),ErrorCode.INVALID_INPUT_VALUE);fail(()->service.list(null,null,Integer.MAX_VALUE,100),ErrorCode.INVALID_INPUT_VALUE);
    }
    @Test void directActivationStaleVersionAndFailedChecksCannotApprove() {
        var p=pending();var current=p;
        fail(()->service.changeStatus(current.partnerId(),new PartnerRequests.Status(current.version(),PartnerStatus.ACTIVE,"우회")),ErrorCode.PARTNER_STATUS_INVALID);
        var r=review(current);
        fail(()->service.review(current.partnerId(),new PartnerRequests.Review(r.version(),r.businessVersion(),r.decision(),new PartnerRequests.Checks(true,false,true,true),r.evidenceReferences(),r.reason())),ErrorCode.INVALID_INPUT_VALUE);
        service.update(p.partnerId(),new PartnerRequests.Update(p.version(),details(),"수정"));
        fail(()->service.review(current.partnerId(),r),ErrorCode.PARTNER_VERSION_CONFLICT);
    }
    @Test void expiredContractCannotBeApprovedAndFutureContractIsNotCandidate() {
        activate();var c=content();
        var expired=new PartnerContent(c.displayName(),c.introduction(),c.publicContact(),List.of(),null,new PartnerContent.Contract("contract","v1",NOW.minusSeconds(100),NOW));
        var p=service.create(new PartnerRequests.Create(UUID.randomUUID(),businessId,new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11"),expired))).response();
        var draft=p;fail(()->service.changeStatus(draft.partnerId(),new PartnerRequests.Status(draft.version(),PartnerStatus.PENDING_REVIEW,"만료 계약")),ErrorCode.INVALID_INPUT_VALUE);
        var future=new PartnerContent(c.displayName(),c.introduction(),c.publicContact(),List.of(),null,new PartnerContent.Contract("contract","v2",NOW.plusSeconds(100),NOW.plusSeconds(200)));
        p=service.update(p.partnerId(),new PartnerRequests.Update(p.version(),new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11"),future),"미래 계약"));
        p=service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),PartnerStatus.PENDING_REVIEW,"검토"));p=service.review(p.partnerId(),review(p));
        assertThat(p.readiness().blockers()).containsExactly("CONTRACT_NOT_STARTED");
    }
    @Test void concurrentDifferentAdminsAndRequestsCreateOneProfileWithTypedConflict() throws Exception {
        long other=newAdmin();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            Callable<String> one=()->concurrentCreate(adminId,start);Callable<String> two=()->concurrentCreate(other,start);
            var a=pool.submit(one);var b=pool.submit(two);start.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder("created","conflict");
            long id=service.list(null,null,0,20).items().get(0).partnerId();assertThat(service.audits(id,0,20).items()).hasSize(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM partner_profile WHERE business_id=?",Long.class,businessId)).isEqualTo(1);
        } finally {pool.shutdownNow();}
    }
    String concurrentCreate(long who,CountDownLatch start) throws Exception {
        actor.set(who);try {start.await();service.create(request());return "created";}
        catch(BusinessException e) {assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PARTNER_ALREADY_EXISTS);return "conflict";}
        finally {actor.remove();}
    }
    @Test void mismatchedUuidAndDeletedReplayDoNotRestoreAnything() {
        var req=request();var p=service.create(req).response();
        fail(()->service.create(new PartnerRequests.Create(req.clientRequestId(),businessId,new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11"),content()))),ErrorCode.PARTNER_REQUEST_CONFLICT);
        service.delete(p.partnerId(),new PartnerRequests.Delete(p.version(),"계약 종료"));
        fail(()->service.get(p.partnerId()),ErrorCode.PARTNER_NOT_FOUND);fail(()->service.create(req),ErrorCode.PARTNER_DELETED);
        assertThat(readiness.assess(p.partnerId()).candidateEligible()).isFalse();assertThat(service.audits(p.partnerId(),0,20).items()).hasSize(2);
    }
    @Test void auditFailureRollsBackEveryMutation() {
        var p=pending();long before=jdbc.queryForObject("SELECT COUNT(*) FROM partner_profile",Long.class);
        long spare=newBusiness(BusinessType.MOVING_PARTNER);
        jdbc.execute("CREATE FUNCTION reject_partner_audit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'partner audit failed'; END; $$");
        try {
            jdbc.execute("CREATE TRIGGER reject_partner_audit BEFORE INSERT ON partner_profile_audit FOR EACH ROW EXECUTE FUNCTION reject_partner_audit()");
            assertThatThrownBy(()->service.create(new PartnerRequests.Create(UUID.randomUUID(),spare,details()))).hasStackTraceContaining("partner audit failed");
            assertThatThrownBy(()->service.review(p.partnerId(),review(p))).hasStackTraceContaining("partner audit failed");
            assertThatThrownBy(()->service.update(p.partnerId(),new PartnerRequests.Update(p.version(),details(),"수정"))).hasStackTraceContaining("partner audit failed");
            assertThatThrownBy(()->service.changeStatus(p.partnerId(),new PartnerRequests.Status(p.version(),PartnerStatus.SUSPENDED,"중지"))).hasStackTraceContaining("partner audit failed");
            assertThatThrownBy(()->service.delete(p.partnerId(),new PartnerRequests.Delete(p.version(),"삭제"))).hasStackTraceContaining("partner audit failed");
            assertThat(service.get(p.partnerId())).isEqualTo(p);assertThat(service.audits(p.partnerId(),0,20).items()).hasSize(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM partner_profile",Long.class)).isEqualTo(before);
        } finally {jdbc.execute("DROP TRIGGER IF EXISTS reject_partner_audit ON partner_profile_audit");jdbc.execute("DROP FUNCTION reject_partner_audit()");}
    }
    static void fail(Runnable run,ErrorCode code) {assertThatThrownBy(run::run).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(code));}
}
