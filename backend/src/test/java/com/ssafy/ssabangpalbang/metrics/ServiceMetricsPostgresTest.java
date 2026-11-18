package com.ssafy.ssabangpalbang.metrics;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers
class ServiceMetricsPostgresTest {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    JdbcTemplate jdbc; ServiceMetricsService service; TransactionTemplate tx; long member;
    final Instant now=Instant.parse("2026-10-30T05:00:00Z");
    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword());
        Flyway.configure().dataSource(ds).load().migrate(); jdbc=new JdbcTemplate(ds);
        jdbc.update("DELETE FROM service_metric_event");jdbc.update("DELETE FROM service_metric_consent");
        tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        service=new ServiceMetricsService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(true,7,"test-consent",true));
    }
    @Test void consentDedupConflictAndWithdrawal() {
        var request=new MetricRequest(UUID.randomUUID(),MetricType.APP_RETURN,"GENERAL",null,"APP");
        assertThatThrownBy(()->tx.execute(s->service.recordClient(member,request))).isInstanceOf(BusinessException.class);
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        assertThat((Boolean)tx.execute(s->service.recordClient(member,request))).isTrue();
        assertThat((Boolean)tx.execute(s->service.recordClient(member,request))).isFalse();
        assertThatThrownBy(()->tx.execute(s->service.recordClient(member,new MetricRequest(request.eventId(),MetricType.REPORT_VIEW,"GENERAL",1L,"APP")))).isInstanceOf(BusinessException.class);
        assertThat(service.summary(LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31")).stream().mapToLong(MetricSummary::events).sum()).isEqualTo(1);
        tx.executeWithoutResult(s->service.revoke(member));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=?",Long.class,member)).isZero();
    }
    @Test void serverFactsCannotBeForgedAndDisabledPolicyCannotCollect() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        assertThatThrownBy(()->tx.execute(s->service.recordClient(member,new MetricRequest(UUID.randomUUID(),MetricType.PAYMENT_RECEIVED,"GENERAL",null,"APP")))).isInstanceOf(BusinessException.class);
        var disabled=new ServiceMetricsService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(false,0,"",true));
        assertThat((Boolean)tx.execute(s->disabled.recordServer(member,MetricType.CONTRACT_SIGNED,7L))).isFalse();
    }
    @Test void sourceFactsAreCapturedOnceAndExpiredDataIsRemoved() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        tx.executeWithoutResult(s->service.recordServer(member,MetricType.ONBOARDING_COMPLETED,member));
        tx.executeWithoutResult(s->service.recordServer(member,MetricType.ONBOARDING_COMPLETED,member));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=?",Long.class,member)).isEqualTo(1);
        jdbc.update("UPDATE service_metric_event SET occurred_at=?, expires_at=? WHERE member_id=?",java.sql.Timestamp.from(now.minusSeconds(86400)),java.sql.Timestamp.from(now),member);
        service.expire();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=?",Long.class,member)).isZero();
    }
    @Test void financialFactsHaveNoMemberIdNamespaceEvenOnInternalNumericPort() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        for(var type:List.of(MetricType.CONTRACT_SIGNED,MetricType.INVOICE_ISSUED,MetricType.PAYMENT_RECEIVED))
            assertThatThrownBy(()->tx.execute(s->service.recordServer(member,type,7L))).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event",Long.class)).isZero();
    }
    @Test void legacyFinancialRowsAreExcludedWithoutRewritingStoredHistory() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        tx.execute(s->service.recordServer(member,MetricType.ONBOARDING_COMPLETED,member));
        jdbc.update("INSERT INTO service_metric_event(member_id,event_id,event_type,origin,resource_kind,placement,fingerprint,occurred_at,expires_at) VALUES (?,?,'PAYMENT_RECEIVED','SERVER','GENERAL','APP',repeat('a',64),?,?)",member,UUID.randomUUID(),java.sql.Timestamp.from(now),java.sql.Timestamp.from(now.plusSeconds(3600)));
        assertThat(service.summary(LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31"))).singleElement().satisfies(r->assertThat(r.eventType()).isEqualTo("ONBOARDING_COMPLETED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event",Long.class)).isEqualTo(2);
    }
    @Test void reconcilesRealOnboardingFactOnlyAfterConsentAndWithoutProfileContent() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        jdbc.update("INSERT INTO member_preference(member_id,purpose,created_at,updated_at,onboarding_completed_at) VALUES (?,'RESIDENCE',?,?,?)",member,java.sql.Timestamp.from(now),java.sql.Timestamp.from(now),java.sql.Timestamp.from(now));
        var reconciler=new ServiceMetricsReconciler(jdbc,service,new MetricsPolicy(true,7,"test-consent",true));
        reconciler.refresh();reconciler.refresh();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=? AND event_type='ONBOARDING_COMPLETED'",Long.class,member)).isEqualTo(1);
    }
    @Test void simultaneousRetriesCannotCreateTwoEvents() throws Exception {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        var r=new MetricRequest(UUID.randomUUID(),MetricType.APP_RETURN,"GENERAL",null,"APP");
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->tx.execute(s->service.recordClient(member,r)));
            var b=pool.submit(()->tx.execute(s->service.recordClient(member,r)));
            assertThat(java.util.List.of(a.get(),b.get())).containsExactlyInAnyOrder(true,false);
        } finally {pool.shutdownNow();}
    }
    @Test void editingAnOldProfileAfterConsentIsNotANewOnboarding() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        jdbc.update("INSERT INTO member_preference(member_id,purpose,created_at,updated_at) VALUES (?,'RESIDENCE',?,?)",member,java.sql.Timestamp.from(now.minusSeconds(86400)),java.sql.Timestamp.from(now));
        new ServiceMetricsReconciler(jdbc,service,new MetricsPolicy(true,7,"test-consent",true)).refresh();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=?",Long.class,member)).isZero();
    }
    @Test void expirySkipsMemberBeingUpdatedInsteadOfDeletingReplayRow() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        var r=new MetricRequest(UUID.randomUUID(),MetricType.APP_RETURN,"GENERAL",null,"APP");
        tx.executeWithoutResult(s->service.recordClient(member,r));
        jdbc.update("UPDATE service_metric_event SET occurred_at=?,expires_at=? WHERE member_id=?",java.sql.Timestamp.from(now.minusSeconds(86400)),java.sql.Timestamp.from(now),member);
        tx.executeWithoutResult(s->{
            jdbc.queryForObject("SELECT id FROM member WHERE id=? FOR UPDATE",Long.class,member);
            var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
            try { assertThat(pool.submit(service::expire).get(5,java.util.concurrent.TimeUnit.SECONDS)).isZero(); }
            catch(Exception e){throw new AssertionError(e);} finally {pool.shutdownNow();}
            assertThat(service.recordClient(member,r)).isFalse();
        });
        assertThat(service.expire()).isEqualTo(1);
    }
    @Test void kstStartIncludedEndExcludedAndWithdrawalPurgesBothTables() {
        tx.executeWithoutResult(s->service.consent(member,"test-consent"));
        tx.executeWithoutResult(s->service.recordClient(member,new MetricRequest(UUID.randomUUID(),MetricType.APP_RETURN,"GENERAL",null,"APP")));
        jdbc.update("UPDATE service_metric_event SET occurred_at=? WHERE member_id=?",java.sql.Timestamp.from(Instant.parse("2026-10-29T15:00:00Z")),member);
        assertThat(service.summary(LocalDate.parse("2026-10-29"),LocalDate.parse("2026-10-30"))).isEmpty();
        assertThat(service.summary(LocalDate.parse("2026-10-30"),LocalDate.parse("2026-10-31"))).hasSize(1);
        tx.executeWithoutResult(s->new com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository(jdbc).deletePersonalData(member,now));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_event WHERE member_id=?",Long.class,member)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_metric_consent WHERE member_id=?",Long.class,member)).isZero();
    }
}
