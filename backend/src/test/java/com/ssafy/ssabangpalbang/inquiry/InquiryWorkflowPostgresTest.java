package com.ssafy.ssabangpalbang.inquiry;

import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers
class InquiryWorkflowPostgresTest {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    JdbcTemplate jdbc; InquiryWorkflowService service; TransactionTemplate tx; long member,business;
    com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService access;
    InquiryMetricRecorder recorder;
    final Instant now=Instant.parse("2026-10-30T05:00:00Z");
    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();jdbc=new JdbcTemplate(ds);
        tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        // Read real business schema; fixture uses no production person or contact.
        business=jdbc.queryForObject("INSERT INTO business_account(business_type,business_name,contact_name,contact_phone,status,created_by_member_id,updated_by_member_id,client_request_id,request_fingerprint,row_version,created_at,updated_at) VALUES ('MOVING_PARTNER','synthetic','synthetic','01000000000','ACTIVE',?,?,?,repeat('a',64),0,now(),now()) RETURNING id",Long.class,member,member,UUID.randomUUID());
        var policy=new InquiryPolicy(true,30,"test-v1","synthetic notice",Base64.getEncoder().encodeToString(new byte[32]),true);
        long admin=jdbc.queryForObject("INSERT INTO admin_account(login_id,password_hash,name,status,created_at,updated_at) VALUES (?,'unused','synthetic','ACTIVE',now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        access=org.mockito.Mockito.mock(com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService.class);
        org.mockito.Mockito.when(access.requireActiveBmAdmin()).thenReturn(admin);
        var metrics=new com.ssafy.ssabangpalbang.metrics.ServiceMetricsService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new com.ssafy.ssabangpalbang.metrics.MetricsPolicy(true,7,"test-metrics",true));
        recorder=new InquiryMetricRecorder(jdbc,metrics);
        service=new InquiryWorkflowService(jdbc,Clock.fixed(now,ZoneOffset.UTC),policy,new InquiryCipher(policy),(kind,resource,recipient)->{},access,recorder);
    }
    InquiryCreateRequest request(UUID id,boolean agreed){return new InquiryCreateRequest(id,InquiryKind.MOVING,1L,business,"test-v1",agreed,true,"synthetic","01012345678","11680",null);}
    @Test void consentedRealInquiryTransitionsReachCommonMetricsExactlyOnce() {
        jdbc.update("INSERT INTO service_metric_consent(member_id,version,agreed_at) VALUES (?,'test-metrics',?)",member,java.sql.Timestamp.from(now.minusSeconds(1)));
        var request=request(UUID.randomUUID(),true);
        var id=tx.execute(s->service.create(member,request)).id();
        tx.executeWithoutResult(s->service.create(member,request));
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"CONTACT_REACHABLE",business,true)));
        var deliver=new InquiryAction(UUID.randomUUID(),1,"DELIVER",business,true);
        tx.executeWithoutResult(s->service.adminAction(id,deliver));
        tx.executeWithoutResult(s->service.adminAction(id,deliver));
        var complete=new InquiryAction(UUID.randomUUID(),2,"PURPOSE_COMPLETED",business,true);
        tx.executeWithoutResult(s->service.adminAction(id,complete));
        tx.executeWithoutResult(s->service.adminAction(id,complete));
        assertThat(jdbc.queryForList("SELECT event_type FROM service_metric_event WHERE member_id=? ORDER BY event_type",String.class,member))
            .containsExactly("INQUIRY_COMPLETED","INQUIRY_DELIVERED","INQUIRY_RECEIVED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=? AND business_id=? AND origin='SERVER'",Long.class,member,business)).isEqualTo(3);
    }
    @Test void rolledBackOrUnconsentedInquiryDoesNotCreateMetrics() {
        var request=request(UUID.randomUUID(),true);
        tx.executeWithoutResult(s->service.create(member,request));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=?",Long.class,member)).isZero();
        jdbc.update("INSERT INTO service_metric_consent(member_id,version,agreed_at) VALUES (?,'test-metrics',?)",member,java.sql.Timestamp.from(now.minusSeconds(1)));
        UUID rollbackRequest=UUID.randomUUID();
        tx.executeWithoutResult(s->{service.create(member,request(rollbackRequest,true));s.setRollbackOnly();});
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE request_id=?",Long.class,rollbackRequest)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=?",Long.class,member)).isZero();
    }
    @Test void noConsentNoReceiptAndRetriesAreOneEncryptedReceipt() {
        assertThatThrownBy(()->tx.execute(s->service.create(member,request(UUID.randomUUID(),false)))).isInstanceOf(BusinessException.class);
        var r=request(UUID.randomUUID(),true);var first=tx.execute(s->service.create(member,r));
        assertThat(tx.execute(s->service.create(member,r)).id()).isEqualTo(first.id());
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,first.id())).doesNotContain("01012345678","synthetic");
        assertThatThrownBy(()->tx.execute(s->service.get(member+999,first.id()))).isInstanceOf(BusinessException.class);
    }
    @Test void deliveryRequiresReachabilityAndExactlyConsentedRecipientThenWithdrawalErasesOriginal() {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        assertThatThrownBy(()->tx.execute(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"DELIVER",business,true)))).isInstanceOf(BusinessException.class);
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"CONTACT_REACHABLE",business,true)));
        assertThatThrownBy(()->tx.execute(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),1,"DELIVER",business+1,true)))).isInstanceOf(BusinessException.class);
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),1,"DELIVER",business,true)));
        tx.executeWithoutResult(s->service.end(member,id,new InquiryAction(UUID.randomUUID(),2,"WITHDRAW",business,true)));
        var result=tx.execute(s->service.get(member,id));
        assertThat(result.lifecycle()).isEqualTo("WITHDRAWN");assertThat(result.deletionFollowUp()).isEqualTo("REQUIRED");
        assertThat(result.billingCandidate()).isFalse();
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,id)).isNull();
    }
    @Test void thirtyDayBoundaryCannotBeDeliveredAndExpiryPurgesOriginal() {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        jdbc.update("UPDATE bm_inquiry SET received_at=? WHERE id=?",java.sql.Timestamp.from(now.minus(Duration.ofDays(30))),id);
        assertThatThrownBy(()->tx.execute(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"CONTACT_REACHABLE",business,true)))).isInstanceOf(BusinessException.class);
        service.expire();
        assertThat(jdbc.queryForObject("SELECT lifecycle FROM bm_inquiry WHERE id=?",String.class,id)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,id)).isNull();
    }
    @Test void concurrentCancelAndDeliveryHaveOneWinnerAndNoDeliveryAfterWithdrawal() throws Exception {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"CONTACT_REACHABLE",business,true)));
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->{try {tx.execute(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),1,"DELIVER",business,true)));return true;}catch(BusinessException e){return false;}});
            var b=pool.submit(()->{try {tx.execute(s->service.end(member,id,new InquiryAction(UUID.randomUUID(),1,"WITHDRAW",business,true)));return true;}catch(BusinessException e){return false;}});
            assertThat(List.of(a.get(),b.get())).containsExactlyInAnyOrder(true,false);
            var result=tx.execute(s->service.get(member,id));
            if("WITHDRAWN".equals(result.lifecycle()))assertThat(result.deliveryStatus()).isEqualTo("NOT_DELIVERED");
            else {
                tx.executeWithoutResult(s->service.end(member,id,new InquiryAction(UUID.randomUUID(),result.version(),"WITHDRAW",business,true)));
                assertThat(tx.execute(s->service.get(member,id)).deletionFollowUp()).isEqualTo("REQUIRED");
            }
        } finally {pool.shutdownNow();}
    }
    @Test void duplicateDeliveryActionIsOneHistoryAndAccountPurgeErasesOriginal() {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"CONTACT_REACHABLE",business,true)));
        var action=new InquiryAction(UUID.randomUUID(),1,"DELIVER",business,true);
        tx.executeWithoutResult(s->service.adminAction(id,action));tx.executeWithoutResult(s->service.adminAction(id,action));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=? AND action='DELIVER'",Long.class,id)).isEqualTo(1);
        tx.executeWithoutResult(s->new com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository(jdbc).deletePersonalData(member,now));
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,id)).isNull();
        assertThat(jdbc.queryForObject("SELECT deletion_follow_up FROM bm_inquiry WHERE id=?",String.class,id)).isEqualTo("REQUIRED");
    }
    @Test void cancellationNeedsExplicitConfirmationAndTheSameRecipient() {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        assertThatThrownBy(()->tx.execute(s->service.end(member,id,new InquiryAction(UUID.randomUUID(),0,"CANCEL",business,false)))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx.execute(s->service.end(member,id,new InquiryAction(UUID.randomUUID(),0,"CANCEL",business+1,true)))).isInstanceOf(BusinessException.class);
        assertThat(tx.execute(s->service.get(member,id)).lifecycle()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=?",Long.class,id)).isZero();
    }
    @Test void exactRetrySurvivesTheNextDayAndConsentVersionChange() {
        var original=request(UUID.randomUUID(),true);
        var r=new InquiryCreateRequest(original.requestId(),original.kind(),original.resourceId(),business,"test-v1",true,true,"synthetic","01012345678","11680",LocalDate.parse("2026-10-30"));
        var id=tx.execute(s->service.create(member,r)).id();
        var nextPolicy=new InquiryPolicy(true,30,"test-v2","synthetic next notice",Base64.getEncoder().encodeToString(new byte[32]),true);
        var next=new InquiryWorkflowService(jdbc,Clock.fixed(now.plus(Duration.ofDays(1)),ZoneOffset.UTC),nextPolicy,new InquiryCipher(nextPolicy),(k,s,b)->{},access,recorder);
        assertThat(tx.execute(s->next.create(member,r)).id()).isEqualTo(id);
    }
    @Test void validOtherMemberAndChangedPayloadCannotReuseInquiry() {
        var r=request(UUID.randomUUID(),true);var id=tx.execute(s->service.create(member,r)).id();
        long other=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        assertThatThrownBy(()->tx.execute(s->service.get(other,id))).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(com.ssafy.ssabangpalbang.global.error.ErrorCode.INQUIRY_NOT_FOUND));
        assertThatThrownBy(()->tx.execute(s->service.end(other,id,new InquiryAction(UUID.randomUUID(),0,"WITHDRAW",business,true)))).isInstanceOf(BusinessException.class);
        var changed=new InquiryCreateRequest(r.requestId(),r.kind(),r.resourceId(),business,r.consentVersion(),true,true,"different","01012345678","11680",null);
        assertThatThrownBy(()->tx.execute(s->service.create(member,changed))).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(com.ssafy.ssabangpalbang.global.error.ErrorCode.INQUIRY_REQUEST_CONFLICT));
    }
    @Test void invalidSeoulDistrictCannotCreateInquiry() {
        var r=new InquiryCreateRequest(UUID.randomUUID(),InquiryKind.MOVING,1,business,"test-v1",true,true,"synthetic","01012345678","11999",null);
        assertThatThrownBy(()->tx.execute(s->service.create(member,r))).isInstanceOf(BusinessException.class);
    }
    @Test void completedPurposeErasesContactAndEvidenceEventuallyExpires() {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"PURPOSE_COMPLETED",business,true)));
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,id)).isNull();
        jdbc.update("UPDATE bm_inquiry SET evidence_expires_at=? WHERE id=?",java.sql.Timestamp.from(now),id);
        service.expire();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE id=?",Long.class,id)).isZero();
    }
    @Test void memberWithdrawalImmediatelyBlocksContactReadAndFurtherDelivery() {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"CONTACT_REACHABLE",business,true)));
        jdbc.update("UPDATE member SET status='WITHDRAWN' WHERE id=?",member);
        assertThatThrownBy(()->tx.execute(s->service.adminContact(id))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx.execute(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),1,"DELIVER",business,true)))).isInstanceOf(BusinessException.class);
    }
    @Test void requiredRecipientDeletionIsNotFalselyRecordedAsSent() {
        var id=tx.execute(s->service.create(member,request(UUID.randomUUID(),true))).id();
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),0,"CONTACT_REACHABLE",business,true)));
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),1,"DELIVER",business,true)));
        tx.executeWithoutResult(s->service.end(member,id,new InquiryAction(UUID.randomUUID(),2,"WITHDRAW",business,true)));
        assertThat(tx.execute(s->service.get(member,id)).deletionFollowUp()).isEqualTo("REQUIRED");
        jdbc.update("UPDATE bm_inquiry SET evidence_expires_at=? WHERE id=?",java.sql.Timestamp.from(now),id);service.expire();
        assertThat(tx.execute(s->service.get(member,id)).id()).isEqualTo(id);
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),3,"DELETION_REQUESTED",business,true)));
        tx.executeWithoutResult(s->service.adminAction(id,new InquiryAction(UUID.randomUUID(),4,"DELETION_CONFIRMED",business,true)));
        service.expire();assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE id=?",Long.class,id)).isZero();
    }
}
