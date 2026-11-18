package com.ssafy.ssabangpalbang.broker;

import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers @ActiveProfiles("broker-test")
@SpringBootTest(classes=BrokerTestSupport.Application.class,properties={"spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
class BrokerOfficePostgresTest extends BrokerTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @Test void createReplayAndAuditPersistOnce() {
        var req=request();var first=service.create(req);var replay=service.create(req);
        assertThat(first.response().status()).isEqualTo(BrokerStatus.DRAFT);
        assertThat(first.response().externalDisplayEnabled()).isFalse();assertThat(replay.alreadyCreated()).isTrue();
        assertThat(replay.response()).isEqualTo(first.response());
        var logs=service.audits(first.response().officeId(),0,20);
        assertThat(logs.items()).hasSize(1);assertThat(logs.items().get(0).actorAdminId()).isEqualTo(adminId);
        assertThat(logs.items().get(0).details()).isEqualTo(details());
    }
    @Test void confirmationIsInternalOnlyAndEvidenceSurvivesEdit() {
        var c=pending();var approved=service.review(c.officeId(),review(c));
        assertThat(approved.readiness().listingReady()).isTrue();assertThat(approved.externalDisplayEnabled()).isFalse();
        var changed=service.update(c.officeId(),new BrokerRequests.Update(approved.version(),details(),"연락처 재확인"));
        assertThat(changed.status()).isEqualTo(BrokerStatus.DRAFT);assertThat(changed.verification()).isNull();
        assertThat(changed.readiness().listingReady()).isFalse();
        assertThat(service.audits(c.officeId(),0,20).items()).anySatisfy(a->{
            assertThat(a.review()).isNotNull();assertThat(a.review().evidenceReferences()).containsExactly("private-evidence-test");
        });
    }
    @Test void commonBusinessEditInvalidatesOldConfirmation() {
        var c=pending();c=service.review(c.officeId(),review(c));
        var b=businessService.get(businessId);
        businessService.update(businessId,new BusinessUpdateRequest(b.version(),businessDetails("변경된 상호")));
        assertThat(service.get(c.officeId()).readiness().blockers()).contains("BUSINESS_CHANGED");
        assertThat(readiness.assess(c.officeId()).listingReady()).isFalse();
        assertThat(service.list(0,20).items()).anySatisfy(o->assertThat(o.readiness().listingReady()).isFalse());
    }
    @Test void suspendedOrDeletedBusinessBlocksListingsImmediately() {
        var c=pending();c=service.review(c.officeId(),review(c));var b=businessService.get(businessId);
        businessService.changeStatus(businessId,new BusinessStatusChangeRequest(b.version(),BusinessStatus.SUSPENDED,"영업 상태 확인 필요"));
        assertThat(readiness.assess(c.officeId()).blockers()).contains("BUSINESS_INELIGIBLE");
        b=businessService.get(businessId);businessService.delete(businessId,new BusinessDeleteRequest(b.version(),"계약 종료"));
        assertThat(readiness.assess(c.officeId()).listingReady()).isFalse();
    }
    @Test void staleOfficeAndBusinessVersionsCannotConfirm() {
        var c=pending();var original=review(c);var b=businessService.get(businessId);
        businessService.update(businessId,new BusinessUpdateRequest(b.version(),businessDetails("수정")));
        fail(()->service.review(c.officeId(),original),ErrorCode.BROKER_VERSION_CONFLICT);
        service.update(c.officeId(),new BrokerRequests.Update(c.version(),details(),"수정"));
        fail(()->service.review(c.officeId(),review(c)),ErrorCode.BROKER_VERSION_CONFLICT);
    }
    @Test void directVerifiedAndInvalidTransitionsCannotBypassReview() {
        var c=pending();fail(()->service.changeStatus(c.officeId(),new BrokerRequests.Status(c.version(),BrokerStatus.VERIFIED,"우회")),ErrorCode.BROKER_STATUS_INVALID);
        var confirmed=service.review(c.officeId(),review(c));
        var paused=service.changeStatus(c.officeId(),new BrokerRequests.Status(confirmed.version(),BrokerStatus.SUSPENDED,"영업 중지"));
        assertThat(paused.readiness().listingReady()).isFalse();
        fail(()->service.changeStatus(c.officeId(),new BrokerRequests.Status(paused.version(),BrokerStatus.VERIFIED,"재개 우회")),ErrorCode.BROKER_STATUS_INVALID);
        var again=service.changeStatus(c.officeId(),new BrokerRequests.Status(paused.version(),BrokerStatus.PENDING_REVIEW,"재확인"));
        assertThat(service.review(c.officeId(),review(again)).readiness().listingReady()).isTrue();
    }
    @Test void missingEvidenceFutureCheckAndFailedChecksCannotConfirm() {
        var c=pending();var r=review(c);
        for(var bad:List.of(
                new BrokerRequests.Review(r.version(),r.businessVersion(),r.decision(),r.method(),List.of(),r.checkedAt(),null,r.checks(),r.reason()),
                new BrokerRequests.Review(r.version(),r.businessVersion(),r.decision(),r.method(),r.evidenceReferences(),NOW.plusSeconds(1),null,r.checks(),r.reason()),
                new BrokerRequests.Review(r.version(),r.businessVersion(),r.decision(),r.method(),r.evidenceReferences(),r.checkedAt(),NOW,r.checks(),r.reason()),
                new BrokerRequests.Review(r.version(),r.businessVersion(),r.decision(),r.method(),r.evidenceReferences(),r.checkedAt(),null,new BrokerRequests.Checks(true,false,true,true),r.reason()))) {
            fail(()->service.review(c.officeId(),bad),ErrorCode.INVALID_INPUT_VALUE);
        }
        assertThat(service.get(c.officeId()).status()).isEqualTo(BrokerStatus.PENDING_REVIEW);
    }
    @Test void nonSeoulEmptyRequiredAndControlsRejected() {
        var d=details();for(var bad:List.of(
                new BrokerDetails(d.officeName(),d.address(),d.registrationNumber(),d.representativeName(),d.contactName(),d.contactPhone(),Set.of("26")),
                new BrokerDetails(" ",d.address(),d.registrationNumber(),d.representativeName(),d.contactName(),d.contactPhone(),d.serviceRegionCodes()),
                new BrokerDetails(d.officeName(),d.address(),"bad\nnumber",d.representativeName(),d.contactName(),d.contactPhone(),d.serviceRegionCodes()))) {
            fail(()->service.create(new BrokerRequests.Create(UUID.randomUUID(),businessId,bad)),ErrorCode.INVALID_INPUT_VALUE);
        }
    }
    @Test void mismatchedReplayDuplicateOfficeAndDeletedReplayFailClosed() {
        var req=request();var c=service.create(req).response();
        fail(()->service.create(new BrokerRequests.Create(req.clientRequestId(),businessId,new BrokerDetails("다른 상호",details().address(),details().registrationNumber(),"대표","담당","01012345678",Set.of("11")))),ErrorCode.BROKER_REQUEST_CONFLICT);
        fail(()->service.create(request()),ErrorCode.BROKER_ALREADY_EXISTS);
        service.delete(c.officeId(),new BrokerRequests.Delete(c.version(),"계약 종료"));
        fail(()->service.get(c.officeId()),ErrorCode.BROKER_NOT_FOUND);
        fail(()->service.create(req),ErrorCode.BROKER_DELETED);
        assertThat(readiness.assess(c.officeId()).listingReady()).isFalse();
        assertThat(service.audits(c.officeId(),0,20).items()).hasSize(2);
    }
    @Test void rejectsPaginationOverflowAndMissingAdmin() {
        fail(()->service.list(Integer.MAX_VALUE,100),ErrorCode.INVALID_INPUT_VALUE);
        actor.remove();fail(()->service.create(request()),ErrorCode.ADMIN_SESSION_REQUIRED);
    }
    @Test void concurrentExactRetriesHaveSingleOfficeAndAudit() throws Exception {
        var req=request();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            Callable<BrokerOfficeServiceResult> call=()->{actor.set(adminId);try {start.await();var r=service.create(req);return new BrokerOfficeServiceResult(r.response().officeId(),r.alreadyCreated());}finally{actor.remove();}};
            var one=pool.submit(call);var two=pool.submit(call);start.countDown();
            var a=one.get(20,TimeUnit.SECONDS);var b=two.get(20,TimeUnit.SECONDS);
            assertThat(a.id()).isEqualTo(b.id());assertThat(List.of(a.replay(),b.replay())).containsExactlyInAnyOrder(false,true);
            assertThat(service.audits(a.id(),0,20).items()).hasSize(1);
        } finally {pool.shutdownNow();}
    }
    record BrokerOfficeServiceResult(Long id,boolean replay) {}
    @Test void auditFailureRollsBackStateAndEvidence() {
        var c=pending();jdbc.execute("CREATE FUNCTION reject_broker_audit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'broker audit failed'; END; $$");
        try {
            jdbc.execute("CREATE TRIGGER reject_broker_audit BEFORE INSERT ON broker_office_audit FOR EACH ROW EXECUTE FUNCTION reject_broker_audit()");
            assertThatThrownBy(()->service.review(c.officeId(),review(c))).hasStackTraceContaining("broker audit failed");
            assertThatThrownBy(()->service.update(c.officeId(),new BrokerRequests.Update(c.version(),details(),"변경"))).hasStackTraceContaining("broker audit failed");
            assertThatThrownBy(()->service.delete(c.officeId(),new BrokerRequests.Delete(c.version(),"삭제"))).hasStackTraceContaining("broker audit failed");
            assertThat(service.get(c.officeId())).isEqualTo(c);assertThat(service.audits(c.officeId(),0,20).items()).hasSize(2);
        } finally {jdbc.execute("DROP TRIGGER IF EXISTS reject_broker_audit ON broker_office_audit");jdbc.execute("DROP FUNCTION reject_broker_audit()");}
    }
    static void fail(Runnable run,ErrorCode error) {
        assertThatThrownBy(run::run).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(error));
    }
}
