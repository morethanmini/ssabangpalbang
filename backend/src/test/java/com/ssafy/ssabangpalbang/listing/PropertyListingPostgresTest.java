package com.ssafy.ssabangpalbang.listing;

import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import jakarta.persistence.EntityManager;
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

@Tag("postgres") @Testcontainers @ActiveProfiles("listing-test")
@SpringBootTest(classes={ListingTestSupport.Application.class,PropertyListingPostgresTest.QueryBoundaryConfiguration.class},properties={"spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
class PropertyListingPostgresTest extends ListingTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManager entities;
    @Autowired QueryBoundary boundary;
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @Test void draftReplayKeepsSingleAuditAndAskingPriceNotTransactionPrice() {
        var r=request();var l=service.create(r).response();var replay=service.create(r);
        assertThat(replay.alreadyCreated()).isTrue();assertThat(replay.response()).isEqualTo(l);
        assertThat(l.priceType()).isEqualTo("ASKING");assertThat(l.externalDisplayEnabled()).isFalse();assertThat(l.inquiryEnabled()).isFalse();
        assertThat(service.audits(l.listingId(),0,20).items()).hasSize(1);
        assertThatThrownBy(()->service.create(new ListingRequests.Create(r.clientRequestId(),officeId,"different",details())))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_REQUEST_CONFLICT);
    }
    @Test void duplicateReferenceAcrossAdminsAndDeletedRetryNeverRestore() {
        var r=request();var l=service.create(r).response();
        actor.set(newAdmin());
        assertThatThrownBy(()->service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,r.sourceReference(),details())))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_DUPLICATE_REFERENCE);
        service.delete(l.listingId(),new ListingRequests.Delete(l.version(),"중복 원본 정리"));actor.set(adminId);
        assertThatThrownBy(()->service.create(r)).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_DELETED);
        assertThatThrownBy(()->service.get(l.listingId())).isInstanceOf(BusinessException.class);
        assertThat(service.revision(l.listingId(),1L).details()).isEqualTo(r.details());
        assertThat(service.audits(l.listingId(),0,20).items()).hasSize(2);
    }
    @Test void concurrentDifferentActorsCreateOneSourceReference() throws Exception {
        long other=newAdmin();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        var r=request();
        try {
            Callable<String> first=()->collision(adminId,r,start),second=()->collision(other,r,start);
            var a=pool.submit(first);var b=pool.submit(second);start.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder("created","duplicate");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM property_listing",Long.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM property_listing_audit",Long.class)).isEqualTo(1);
        } finally {pool.shutdownNow();assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue();}
    }
    private String collision(long who,ListingRequests.Create r,CountDownLatch start) throws Exception {
        actor.set(who);try {start.await(10,TimeUnit.SECONDS);service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,r.sourceReference(),details()));return "created";}
        catch(BusinessException e) {if(e.getErrorCode()==ErrorCode.LISTING_DUPLICATE_REFERENCE)return "duplicate";throw e;}finally {actor.remove();}
    }
    @Test void editRevokesApprovalAndPreservesImmutableDetailRevisions() {
        var l=approved();long id=l.listingId();var original=l.details();
        assertThat(l.readiness().candidateEligible()).isTrue();assertThat(l.approvedDetailsRevision()).isEqualTo(1);
        l=service.update(id,new ListingRequests.Update(l.version(),new ListingDetails(apartmentId,content("수정된 매물")),"내용 확인"));
        assertThat(l.status()).isEqualTo(ListingStatus.DRAFT);assertThat(l.approvedDetailsRevision()).isNull();assertThat(l.readiness().candidateEligible()).isFalse();
        assertThat(service.revision(id,1L).details()).isEqualTo(original);
        assertThat(service.revision(id,2L).details()).isEqualTo(l.details());
        long v=l.version();l=service.update(id,new ListingRequests.Update(v,l.details(),"동일 내용 재확인"));
        assertThat(l.version()).isEqualTo(v+1);assertThat(l.detailsRevision()).isEqualTo(3);
        assertThat(service.audits(id,0,20).items()).anySatisfy(a->assertThat(a.review()).isNotNull());
    }
    @Test void reviewChecksEveryVersionAndMappingFingerprintAndRejectsDirectActivation() {
        var l=pending();long id=l.listingId();var r=review(l);
        assertThatThrownBy(()->service.review(id,new ListingRequests.Review(r.version(),r.businessVersion(),r.officeVersion()+1,r.apartmentFingerprint(),r.decision(),r.checks(),r.evidenceReferences(),r.reason())))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_VERSION_CONFLICT);
        assertThatThrownBy(()->service.review(id,new ListingRequests.Review(r.version(),r.businessVersion()+1,r.officeVersion(),r.apartmentFingerprint(),r.decision(),r.checks(),r.evidenceReferences(),r.reason())))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_VERSION_CONFLICT);
        assertThatThrownBy(()->service.review(id,new ListingRequests.Review(r.version(),r.businessVersion(),r.officeVersion(),"0".repeat(64),r.decision(),r.checks(),r.evidenceReferences(),r.reason())))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_VERSION_CONFLICT);
        assertThatThrownBy(()->service.changeStatus(id,new ListingRequests.Status(l.version(),ListingStatus.ACTIVE,"우회")))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_STATUS_INVALID);
        service.review(id,r);
        assertThatThrownBy(()->service.update(id,new ListingRequests.Update(r.version(),details(),"낡은 수정")))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_VERSION_CONFLICT);
    }
    @Test void correctionRejectionSuspendAndReReviewRetainEvidence() {
        var l=pending();
        for(var decision:List.of(ListingRequests.Decision.NEEDS_CORRECTION,ListingRequests.Decision.REJECT)) {
            var r=review(l);l=service.review(l.listingId(),new ListingRequests.Review(r.version(),r.businessVersion(),r.officeVersion(),r.apartmentFingerprint(),decision,null,List.of("private-negative-evidence"),"보완/반려"));
            assertThat(l.readiness().candidateEligible()).isFalse();
            l=service.changeStatus(l.listingId(),new ListingRequests.Status(l.version(),ListingStatus.PENDING_REVIEW,"재검수"));
        }
        l=service.review(l.listingId(),review(l));l=service.changeStatus(l.listingId(),new ListingRequests.Status(l.version(),ListingStatus.SUSPENDED,"노출 중단"));
        assertThat(readiness.assess(l.listingId()).candidateEligible()).isFalse();
        l=service.changeStatus(l.listingId(),new ListingRequests.Status(l.version(),ListingStatus.PENDING_REVIEW,"재확인"));
        l=service.review(l.listingId(),review(l));assertThat(l.readiness().candidateEligible()).isTrue();
    }
    @Test void currentBusinessSuspensionIsNotHiddenByPersistenceContext() {
        var l=approved();
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            entities.find(com.ssafy.ssabangpalbang.business.domain.BusinessPartner.class,businessId);
            outside().update("UPDATE business_account SET status='SUSPENDED' WHERE id=?",businessId);
            assertThat(readiness.assess(l.listingId()).blockers()).contains("BUSINESS_INELIGIBLE");
        });
    }
    @Test void currentOfficeVersionAndExpiryAreNotHiddenByPersistenceContext() {
        var l=approved();
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            entities.find(com.ssafy.ssabangpalbang.broker.domain.BrokerOffice.class,officeId);
            outside().update("UPDATE broker_office SET row_version=row_version+1 WHERE id=?",officeId);
            assertThat(readiness.assess(l.listingId()).blockers()).contains("OFFICE_CHANGED");
        });
        jdbc.update("UPDATE broker_office SET status='EXPIRED' WHERE id=?",officeId);
        assertThat(readiness.assess(l.listingId()).candidateEligible()).isFalse();
    }
    @Test void apartmentIdentityChangeRequiresNewReviewEvenWhenEntityCached() {
        var l=approved();var original=l.apartment();
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            entities.find(com.ssafy.ssabangpalbang.apartment.domain.Apartment.class,apartmentId);
            outside().update("UPDATE apartment SET address='서울특별시 정정로 2' WHERE id=?",apartmentId);
            assertThat(readiness.assess(l.listingId()).blockers()).contains("APARTMENT_CHANGED");
        });
        assertThat(service.revision(l.listingId(),1L).apartment()).isEqualTo(original);
    }
    private JdbcTemplate outside() {return new JdbcTemplate(new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword()));}
    @Test void invalidOrNonSeoulApartmentAndBadPricesCannotBeRegistered() {
        assertThatThrownBy(()->service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,"unknown",new ListingDetails(Long.MAX_VALUE,content("없음")))))
                .isInstanceOf(BusinessException.class);
        long outside=newApartment("41135","서울 외");
        assertThatThrownBy(()->service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,"outside",new ListingDetails(outside,content("외부")))))
                .isInstanceOf(BusinessException.class);
        var c=content("불가능한 호가");
        for(var price:List.of(new ListingContent.Price(BigDecimal.ZERO,null,null),new ListingContent.Price(new BigDecimal("1.5"),null,null),
                new ListingContent.Price(new BigDecimal("100"),BigDecimal.ONE,null))) {
            var bad=new ListingContent(c.title(),c.tradeType(),c.exclusiveArea(),c.floorDescription(),price,c.moveInDescription(),c.confirmedOn(),c.publicContact(),c.photos(),c.sourceEvidence(),c.advertisingInformation());
            assertThatThrownBy(()->service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,UUID.randomUUID().toString(),new ListingDetails(apartmentId,bad))))
                    .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        }
    }
    @Test void incompleteDraftAndFutureDateOrUnlicensedPhotoCannotPassSubmission() {
        var draft=new ListingContent("미완성",null,null,null,null,null,null,null,null,null,null);
        var l=service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,"incomplete",new ListingDetails(apartmentId,draft))).response();
        assertThat(l.details().content().price()).isNull();
        assertThatThrownBy(()->service.changeStatus(l.listingId(),new ListingRequests.Status(l.version(),ListingStatus.PENDING_REVIEW,"성급한 제출")))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        var c=content("사진/날짜 검증");
        var future=new ListingContent(c.title(),c.tradeType(),c.exclusiveArea(),c.floorDescription(),c.price(),c.moveInDescription(),LocalDate.of(2026,10,27),c.publicContact(),c.photos(),c.sourceEvidence(),c.advertisingInformation());
        assertThatThrownBy(()->service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,"future",new ListingDetails(apartmentId,future))))
                .isInstanceOf(BusinessException.class);
        var unlicensed=new ListingContent(c.title(),c.tradeType(),c.exclusiveArea(),c.floorDescription(),c.price(),c.moveInDescription(),c.confirmedOn(),c.publicContact(),List.of(new ListingContent.Photo("photo",null)),c.sourceEvidence(),c.advertisingInformation());
        assertThatThrownBy(()->service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,"rights",new ListingDetails(apartmentId,unlicensed))))
                .isInstanceOf(BusinessException.class);
    }
    @Test void officeAndApartmentFiltersAreBoundedAndDoNotDuplicateRows() {
        long otherApartment=newApartment("11680","다른 단지");
        for(int i=0;i<4;i++)service.create(new ListingRequests.Create(UUID.randomUUID(),officeId,"page-"+i,new ListingDetails(i%2==0?apartmentId:otherApartment,content("매물 "+i))));
        var page=service.list(officeId,apartmentId,ListingContent.TradeType.SALE,ListingStatus.DRAFT,0,1);
        assertThat(page.totalElements()).isEqualTo(2);assertThat(page.hasNext()).isTrue();
        var second=service.list(officeId,apartmentId,ListingContent.TradeType.SALE,ListingStatus.DRAFT,1,1);
        assertThat(second.items().get(0).listingId()).isLessThan(page.items().get(0).listingId());
        assertThatThrownBy(()->service.list(null,null,null,null,0,101)).isInstanceOf(BusinessException.class);
    }
    @Test void auditFailureRollsBackCreateEditReviewStatusAndDelete() {
        var draft=service.create(request()).response();var pending=pending();long before=jdbc.queryForObject("SELECT COUNT(*) FROM property_listing",Long.class);
        jdbc.execute("CREATE FUNCTION fail_listing_audit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'simulated listing audit failure'; END; $$");
        try {
            jdbc.execute("CREATE TRIGGER fail_listing_audit BEFORE INSERT ON property_listing_audit FOR EACH ROW EXECUTE FUNCTION fail_listing_audit()");
            assertThatThrownBy(()->service.create(request())).isInstanceOf(RuntimeException.class).hasStackTraceContaining("simulated listing audit failure");
            assertThatThrownBy(()->service.update(draft.listingId(),new ListingRequests.Update(draft.version(),details(),"실패 수정"))).isInstanceOf(RuntimeException.class);
            assertThatThrownBy(()->service.changeStatus(draft.listingId(),new ListingRequests.Status(draft.version(),ListingStatus.PENDING_REVIEW,"실패 제출"))).isInstanceOf(RuntimeException.class);
            assertThatThrownBy(()->service.review(pending.listingId(),review(pending))).isInstanceOf(RuntimeException.class);
            assertThatThrownBy(()->service.delete(draft.listingId(),new ListingRequests.Delete(draft.version(),"실패 삭제"))).isInstanceOf(RuntimeException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM property_listing",Long.class)).isEqualTo(before);
            assertThat(service.get(draft.listingId()).version()).isEqualTo(draft.version());
            assertThat(service.get(pending.listingId()).status()).isEqualTo(ListingStatus.PENDING_REVIEW);
        } finally {jdbc.execute("DROP TRIGGER fail_listing_audit ON property_listing_audit");jdbc.execute("DROP FUNCTION fail_listing_audit()");}
    }
    @Test void revokedBmGrantAndExistingMigrationChecksumsArePreserved() {
        var l=service.create(request()).response();
        assertThat(jdbc.queryForObject("SELECT script FROM flyway_schema_history WHERE version='59' AND success",String.class)).isEqualTo("V59__add_member_block.sql");
        assertThat(jdbc.queryForObject("SELECT script FROM flyway_schema_history WHERE version='60' AND success",String.class)).isEqualTo("V60__add_property_listing.sql");
        assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='51'",Integer.class)).isEqualTo(415702483);
        assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='52'",Integer.class)).isEqualTo(1869457710);
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        assertThatThrownBy(()->service.update(l.listingId(),new ListingRequests.Update(l.version(),details(),"권한 없음")))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.ADMIN_ACCESS_DENIED);
    }
    @Test void listSnapshotSurvivesConcurrentApartmentRemap() throws Exception {listSnapshot("remap");}
    @Test void listSnapshotSurvivesConcurrentStatusChange() throws Exception {listSnapshot("status");}
    @Test void listSnapshotSurvivesConcurrentDeletion() throws Exception {listSnapshot("delete");}
    @Test void listSnapshotRejectsAnExistingLowerIsolationTransaction() {
        var tx=new TransactionTemplate(transactions);tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThatThrownBy(()->tx.executeWithoutResult(t->service.list(null,null,null,null,0,20)))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }
    private void listSnapshot(String change) throws Exception {
        // Real queries and real different-admin writes; the test-only proxy pauses AFTER the real ID/count queries.
        service.create(request());service.create(request());var target=service.create(request()).response();
        long writer=newAdmin(),replacement=newApartment("11680","재연결 단지");
        var selected=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        boundary.afterPage=()->{selected.countDown();try {if(!release.await(15,TimeUnit.SECONDS))throw new IllegalStateException("snapshot test release timeout");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}};
        var future=pool.submit(()->{actor.set(adminId);try{return service.list(officeId,apartmentId,ListingContent.TradeType.SALE,ListingStatus.DRAFT,0,1);}finally{actor.remove();}});
        try {
            if(!selected.await(15,TimeUnit.SECONDS)){future.get(1,TimeUnit.SECONDS);fail("reader did not reach page boundary");}actor.set(writer);
            if(change.equals("remap"))service.update(target.listingId(),new ListingRequests.Update(target.version(),new ListingDetails(replacement,target.details().content()),"동시 재연결"));
            else if(change.equals("status"))service.changeStatus(target.listingId(),new ListingRequests.Status(target.version(),ListingStatus.PENDING_REVIEW,"동시 검토 제출"));
            else service.delete(target.listingId(),new ListingRequests.Delete(target.version(),"동시 삭제"));
            // The existing BM grant locking guarantee must remain: revoke waits for the reader transaction.
            assertThatThrownBy(()->outside().execute((org.springframework.jdbc.core.ConnectionCallback<Integer>) c->{
                c.setAutoCommit(false);
                try(var s=c.createStatement();var d=c.prepareStatement("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'")) {
                    s.execute("SET LOCAL lock_timeout='500ms'");d.setLong(1,adminId);return d.executeUpdate();
                } finally {c.rollback();}
            })).hasStackTraceContaining("lock timeout");
            release.countDown();var page=future.get(15,TimeUnit.SECONDS);
            assertThat(page.totalElements()).isEqualTo(3);assertThat(page.hasNext()).isTrue();assertThat(page.items()).hasSize(1);
            var item=page.items().get(0);assertThat(item.listingId()).isEqualTo(target.listingId());
            assertThat(item.details().apartmentId()).isEqualTo(apartmentId);assertThat(item.status()).isEqualTo(ListingStatus.DRAFT);
            assertThat(jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId)).isEqualTo(1);
            actor.set(adminId);assertThatThrownBy(()->service.get(target.listingId())).isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.ADMIN_ACCESS_DENIED);
        } finally {release.countDown();pool.shutdownNow();assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue();boundary.afterPage=null;actor.set(adminId);}
    }
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    static class QueryBoundaryConfiguration {
        @org.springframework.context.annotation.Bean static QueryBoundary queryBoundary() {return new QueryBoundary();}
    }
    static class QueryBoundary implements org.springframework.beans.factory.config.BeanPostProcessor {
        volatile Runnable afterPage;
        @Override public Object postProcessAfterInitialization(Object bean,String name) {
            if(!name.equals("propertyListingRepository"))return bean;
            var proxy=new org.springframework.aop.framework.ProxyFactory(bean);
            proxy.addAdvice((org.aopalliance.intercept.MethodInterceptor) i->{
                var result=i.proceed();Runnable hook=afterPage;if(i.getMethod().getName().equals("pageIds")&&hook!=null)hook.run();return result;
            });return proxy.getProxy();
        }
    }
}
