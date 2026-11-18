package com.ssafy.ssabangpalbang.businessmetrics;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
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
import static org.mockito.Mockito.*;

@Tag("postgres") @Testcontainers
class BusinessPerformancePostgresTest {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    JdbcTemplate jdbc;TransactionTemplate tx;BusinessPerformanceService service;long member,business;AdminBmAccessService access;
    Instant now=Instant.parse("2026-10-30T05:00:00Z");
    @BeforeEach void setup(){
        var ds=new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword());Flyway.configure().dataSource(ds).load().migrate();
        jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        business=jdbc.queryForObject("INSERT INTO business_account(business_type,business_name,contact_name,contact_phone,status,created_by_member_id,updated_by_member_id,client_request_id,request_fingerprint,row_version,created_at,updated_at) VALUES ('MOVING_PARTNER','synthetic','synthetic','01000000000','ACTIVE',?,?,?,repeat('a',64),0,now(),now()) RETURNING id",Long.class,member,member,UUID.randomUUID());
        long admin=jdbc.queryForObject("INSERT INTO admin_account(login_id,password_hash,name,status,created_at,updated_at) VALUES (?,'unused','synthetic','ACTIVE',now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        access=mock(AdminBmAccessService.class);when(access.requireActiveBmAdmin()).thenReturn(admin);
        var metrics=new MetricsPolicy(true,7,"synthetic-v1",true);
        jdbc.update("INSERT INTO service_metric_consent(member_id,version,agreed_at) VALUES (?,'synthetic-v1',?)",member,java.sql.Timestamp.from(now.minusSeconds(86400)));
        service=new BusinessPerformanceService(jdbc,Clock.fixed(now,ZoneOffset.UTC),metrics,new PerformancePolicy(true,1000,50,3600,600,Set.of()),(k,r,p)->business,access,inquiryPolicy("synthetic-q1"));
    }
    AdPerformanceRequest event(MetricType type,long secondsAgo){return new AdPerformanceRequest(UUID.randomUUID(),type,InquiryKind.MOVING,1,"DETAIL",now.minusSeconds(secondsAgo),1000,50);}
    com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy inquiryPolicy(String version) {
        return new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy(true,30,"synthetic-v1","synthetic notice",
            Base64.getEncoder().encodeToString(new byte[32]),true,true,version);
    }
    com.ssafy.ssabangpalbang.inquiry.workflow.InquiryWorkflowService workflow(Instant at) {
        var p=inquiryPolicy("synthetic-q1");
        return new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryWorkflowService(jdbc,Clock.fixed(at,ZoneOffset.UTC),p,
            new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryCipher(p),(k,r,b,district)->{},access,
            new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryMetricRecorder(jdbc,
                new ServiceMetricsService(jdbc,Clock.fixed(at,ZoneOffset.UTC),new MetricsPolicy(true,7,"synthetic-v1",true))));
    }
    UUID inquiry(Instant at) {
        return tx.execute(s->workflow(at).create(member,new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryCreateRequest(
            UUID.randomUUID(),InquiryKind.MOVING,1,business,"synthetic-v1",true,true,"synthetic","01000000000","11680",null))).id();
    }
    void action(UUID id,long version,String action,Instant at) {
        tx.executeWithoutResult(s->workflow(at).adminAction(id,new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryAction(UUID.randomUUID(),version,action,business,true)));
    }
    void valid(UUID id,long version,Instant at) {
        tx.executeWithoutResult(s->workflow(at).adminAction(id,new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryAction(
            UUID.randomUUID(),version,"REVIEW_VALID",business,true,null,"synthetic-q1",true,true)));
    }
    BusinessPerformanceReport report(LocalDate from,LocalDate to) {return tx.execute(s->service.reportForAdmin(business,from,to));}
    long stage(BusinessPerformanceReport r,String stage) {return r.inquiries().stream().filter(row->row.stage().equals(stage)).mapToLong(BusinessPerformanceReport.InquiryRow::count).sum();}
    @Test void realAcceptanceAndCurrentValidityReplaceUnavailablePlaceholdersAndDisputeRemovesValidity() {
        UUID id=inquiry(now);action(id,0,"CONTACT_REACHABLE",now);action(id,1,"DELIVER",now);action(id,2,"RECIPIENT_ACCEPT",now);valid(id,3,now);
        var from=LocalDate.parse("2026-10-30");var to=from.plusDays(1);var r=report(from,to);
        assertThat(stage(r,"INQUIRY_ACCEPTED")).isEqualTo(1);assertThat(stage(r,"INQUIRY_VALID")).isEqualTo(1);
        assertThat(r.unavailableStages()).doesNotContainKeys("recipientAcceptance","validInquiry").containsEntry("contractInvoicePayment","NO_IMPLEMENTED_SOURCE");
        action(id,4,"DISPUTE",now);r=report(from,to);
        assertThat(stage(r,"INQUIRY_ACCEPTED")).isEqualTo(1);assertThat(stage(r,"INQUIRY_VALID")).isZero();assertThat(stage(r,"INQUIRY_DISPUTED")).isEqualTo(1);
        valid(id,5,now);assertThat(stage(report(from,to),"INQUIRY_VALID")).isEqualTo(1);
        tx.executeWithoutResult(s->workflow(now).end(member,id,new com.ssafy.ssabangpalbang.inquiry.workflow.InquiryAction(UUID.randomUUID(),6,"WITHDRAW",business,true)));
        assertThat(stage(report(from,to),"INQUIRY_VALID")).isZero();
    }
    @Test void acceptanceUsesItsOwnKstDateAndInquiryRowsAreBusinessScoped() {
        Instant before=Instant.parse("2026-10-29T14:59:59Z"),boundary=Instant.parse("2026-10-29T15:00:00Z");
        UUID id=inquiry(before);action(id,0,"CONTACT_REACHABLE",before);action(id,1,"DELIVER",before);action(id,2,"RECIPIENT_ACCEPT",boundary);valid(id,3,boundary.plusSeconds(1));
        assertThat(stage(report(LocalDate.parse("2026-10-29"),LocalDate.parse("2026-10-30")),"INQUIRY_ACCEPTED")).isZero();
        assertThat(stage(report(LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31")),"INQUIRY_ACCEPTED")).isEqualTo(1);
        assertThat(tx.execute(s->service.reportForAdmin(business+999,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31"))).inquiries()).isEmpty();
        tx.executeWithoutResult(s->service.grantViewer(business,member));
        assertThat(stage(tx.execute(s->service.reportForBusiness(member,business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31"))),"INQUIRY_VALID")).isEqualTo(1);
    }
    @Test void changedOrUnapprovedPolicyNeverReportsOldValidityAsCurrentlyEligible() {
        UUID id=inquiry(now);action(id,0,"CONTACT_REACHABLE",now);action(id,1,"DELIVER",now);action(id,2,"RECIPIENT_ACCEPT",now);valid(id,3,now);
        var from=LocalDate.parse("2026-10-30");var to=from.plusDays(1);
        service=new BusinessPerformanceService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(true,7,"synthetic-v1",true),
            new PerformancePolicy(true,1000,50,3600,600,Set.of()),(k,r,p)->business,access,inquiryPolicy("synthetic-q2"));
        assertThat(stage(report(from,to),"INQUIRY_VALID")).isZero();
        service=new BusinessPerformanceService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(true,7,"synthetic-v1",true),
            new PerformancePolicy(true,1000,50,3600,600,Set.of()),(k,r,p)->business,access,inquiryPolicy(null));
        var r=report(from,to);assertThat(stage(r,"INQUIRY_ACCEPTED")).isEqualTo(1);assertThat(stage(r,"INQUIRY_VALID")).isZero();
        assertThat(r.unavailableStages()).containsEntry("validInquiry","POLICY_PENDING");
    }
    @Test void rejectionAndInvalidityAreSeparateStagesAndWithdrawnMemberHasNoValidCount() {
        UUID rejected=inquiry(now);action(rejected,0,"CONTACT_REACHABLE",now);action(rejected,1,"DELIVER",now);action(rejected,2,"RECIPIENT_REJECT",now);
        var from=LocalDate.parse("2026-10-30");var to=from.plusDays(1);
        assertThat(stage(report(from,to),"INQUIRY_REJECTED")).isEqualTo(1);assertThat(stage(report(from,to),"INQUIRY_INVALID")).isEqualTo(1);
        UUID id=inquiry(now);action(id,0,"CONTACT_REACHABLE",now);action(id,1,"DELIVER",now);action(id,2,"RECIPIENT_ACCEPT",now);valid(id,3,now);
        jdbc.update("UPDATE member SET status='WITHDRAWN' WHERE id=?",member);
        assertThat(stage(report(from,to),"INQUIRY_VALID")).isZero();
    }
    @Test void twoQualifiedImpressionsAndOneAttributedClickMeanFiftyPercent(){
        var first=event(MetricType.AD_IMPRESSION,1200);var second=event(MetricType.AD_IMPRESSION,300);
        tx.executeWithoutResult(s->service.record(member,first));tx.executeWithoutResult(s->service.record(member,second));
        tx.executeWithoutResult(s->service.record(member,event(MetricType.AD_CLICK,299)));
        assertThat(tx.execute(s->service.record(member,second)).recorded()).isFalse();
        var r=tx.execute(s->service.reportForAdmin(business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31")));
        assertThat(r.ads()).hasSize(1);assertThat(r.ads().get(0).qualifiedImpressions()).isEqualTo(2);
        assertThat(r.ads().get(0).attributedClicks()).isEqualTo(1);assertThat(r.ads().get(0).ctrPercent()).isEqualByComparingTo("50.00");
    }
    @Test void differentBodyReplayAndCrossBusinessReadAreDeniedAndSelfClicksExcluded(){
        var r=event(MetricType.AD_IMPRESSION,300);tx.executeWithoutResult(s->service.record(member,r));
        var changed=new AdPerformanceRequest(r.eventId(),MetricType.AD_CLICK,r.kind(),r.resourceId(),r.placement(),r.occurredAt(),1000,50);
        assertThatThrownBy(()->tx.execute(s->service.record(member,changed))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx.execute(s->service.reportForBusiness(member,business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31")))).isInstanceOf(BusinessException.class);
        tx.executeWithoutResult(s->service.grantViewer(business,member));
        assertThat(tx.execute(s->service.record(member,event(MetricType.AD_CLICK,299))).exclusionReason()).isEqualTo("SELF");
        assertThat(tx.execute(s->service.reportForBusiness(member,business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31"))).ads()).hasSize(1);
        tx.executeWithoutResult(s->service.revokeViewer(business,member));
        assertThatThrownBy(()->tx.execute(s->service.reportForBusiness(member,business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31")))).isInstanceOf(BusinessException.class);
    }
    @Test void lateImpressionReattributesPreviouslyUnattributedClick(){
        var click=event(MetricType.AD_CLICK,299);
        assertThat(tx.execute(s->service.record(member,click)).exclusionReason()).isEqualTo("NO_ATTRIBUTABLE_IMPRESSION");
        tx.executeWithoutResult(s->service.record(member,event(MetricType.AD_IMPRESSION,300)));
        var report=tx.execute(s->service.reportForAdmin(business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31")));
        assertThat(report.ads().get(0).attributedClicks()).isEqualTo(1);
        assertThat(tx.execute(s->service.record(member,click)).quality()).isEqualTo("QUALIFIED");
    }
    @Test void consentWithdrawalAndAccountPurgeRemovePerformanceAndScopedGrants(){
        tx.executeWithoutResult(s->service.record(member,event(MetricType.AD_IMPRESSION,300)));
        var metrics=new ServiceMetricsService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(true,7,"synthetic-v1",true));
        tx.executeWithoutResult(s->metrics.revoke(member));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM business_performance_event WHERE member_id=?",Long.class,member)).isZero();
        tx.executeWithoutResult(s->service.grantViewer(business,member));
        tx.executeWithoutResult(s->new com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository(jdbc).deletePersonalData(member,now));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM business_metric_viewer WHERE member_id=?",Long.class,member)).isZero();
    }
    @Test void midnightUsesImpressionCohortAndLateClickNeverMakesCtrExceedHundred(){
        now=Instant.parse("2026-10-29T15:02:00Z");
        service=new BusinessPerformanceService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(true,7,"synthetic-v1",true),
            new PerformancePolicy(true,1000,50,3600,600,Set.of()),(k,r,p)->business,access,inquiryPolicy("synthetic-q1"));
        tx.executeWithoutResult(s->service.record(member,event(MetricType.AD_IMPRESSION,180)));
        tx.executeWithoutResult(s->service.record(member,event(MetricType.AD_CLICK,60)));
        var first=tx.execute(s->service.reportForAdmin(business,LocalDate.parse("2026-10-29"),LocalDate.parse("2026-10-30"))).ads().get(0);
        assertThat(first.qualifiedImpressions()).isEqualTo(1);assertThat(first.qualifiedClicksInPeriod()).isZero();
        assertThat(first.ctrPercent()).isEqualByComparingTo("100.00");
        var next=tx.execute(s->service.reportForAdmin(business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31"))).ads().get(0);
        assertThat(next.qualifiedImpressions()).isZero();assertThat(next.qualifiedClicksInPeriod()).isEqualTo(1);assertThat(next.ctrPercent()).isNull();
    }
    @Test void knownInternalTrafficLowVisibilityAndDuplicateIdsRemainExcluded(){
        var r=event(MetricType.AD_IMPRESSION,300);tx.executeWithoutResult(s->service.record(member,r));
        assertThat(tx.execute(s->service.record(member,event(MetricType.AD_IMPRESSION,299))).exclusionReason()).isEqualTo("DUPLICATE");
        var low=new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_IMPRESSION,InquiryKind.MOVING,1,"DETAIL",now.minusSeconds(1200),999,49);
        assertThat(tx.execute(s->service.record(member,low)).exclusionReason()).isEqualTo("NOT_VISIBLE");
        var internal=new BusinessPerformanceService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(true,7,"synthetic-v1",true),
            new PerformancePolicy(true,1000,50,3600,600,Set.of(member)),(k,id,p)->business,access,inquiryPolicy("synthetic-q1"));
        assertThat(tx.execute(s->internal.record(member,event(MetricType.AD_CLICK,298))).exclusionReason()).isEqualTo("INTERNAL_OR_AUTOMATION");
    }
    @Test void expirationErasesImpressionAndAttributedClickTogether(){
        tx.executeWithoutResult(s->service.record(member,event(MetricType.AD_IMPRESSION,300)));
        tx.executeWithoutResult(s->service.record(member,event(MetricType.AD_CLICK,299)));
        jdbc.update("UPDATE business_performance_event SET expires_at=? WHERE member_id=? AND event_type='AD_IMPRESSION'",java.sql.Timestamp.from(now),member);
        service.expire();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM business_performance_event WHERE member_id=?",Long.class,member)).isZero();
    }
    @Test void lateImpressionAlsoRepairsTheOldImpressionSlotFreedByReattribution(){
        var base=now.minusSeconds(2000);
        for(long resource:List.of(1L,2L)){
            var i0=new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_IMPRESSION,InquiryKind.MOVING,resource,"DETAIL",base,1000,50);
            var i1=new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_IMPRESSION,InquiryKind.MOVING,resource,"DETAIL",base.plusSeconds(1000),1000,50);
            var c1=new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_CLICK,InquiryKind.MOVING,resource,"DETAIL",base.plusSeconds(1100),1000,50);
            var c2=new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_CLICK,InquiryKind.MOVING,resource,"DETAIL",base.plusSeconds(1800),1000,50);
            var order=resource==1?List.of(i0,c1,c2,i1):List.of(i0,i1,c1,c2);
            for(var event:order)tx.executeWithoutResult(s->service.record(member,event));
        }
        var report=tx.execute(s->service.reportForAdmin(business,LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31")));
        assertThat(report.ads()).hasSize(2);
        for(var row:report.ads()){
            assertThat(row.qualifiedImpressions()).isEqualTo(2);
            assertThat(row.attributedClicks()).isEqualTo(2);
            assertThat(row.ctrPercent()).isEqualByComparingTo("100.00");
        }
    }
}
