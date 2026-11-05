package com.ssafy.ssabangpalbang.identityverification.flow;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.*;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationRequests.Start;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationSettings.Mode;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.ReflectionTestUtils;
import jakarta.servlet.http.Cookie;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres")
@SpringBootTest(properties={"spring.kafka.listener.auto-startup=false","management.health.redis.enabled=false",
    "ssabangpalbang.identity-verification.storage-enabled=true","ssabangpalbang.identity-verification.api-enabled=true",
    "ssabangpalbang.identity-verification.mode=LIVE","ssabangpalbang.identity-verification.contract-approved=true",
    "ssabangpalbang.identity-verification.privacy-approved=true","ssabangpalbang.identity-verification.consent-version=identity-test-v1",
    "ssabangpalbang.identity-verification.backup-exclusion-verified=true",
    "ssabangpalbang.identity-verification.store-id=store-00000000-0000-4000-8000-000000000001",
    "ssabangpalbang.identity-verification.channel-key=channel-key-00000000-0000-4000-8000-000000000002",
    "ssabangpalbang.identity-verification.api-secret=synthetic-portone-secret",
    "ssabangpalbang.identity-verification.current-name-key-id=test",
    "ssabangpalbang.identity-verification.name-keys.test=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "ssabangpalbang.residence-evidence.reviewer-admin-ids=7"})
@ActiveProfiles("test") @Testcontainers @AutoConfigureMockMvc @Import(IdentityVerificationFlowPostgresTest.Config.class)
class IdentityVerificationFlowPostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=Be033PostgresContainerFactory.create();
    static final Instant NOW=Instant.parse("2026-11-05T01:00:00Z");
    static final Start START=new Start("RESIDENCY",true,"identity-test-v1");
    static final String NAME="합성사용자";
    static final AdminPrincipal REVIEWER=new AdminPrincipal(7L,"test-reviewer","심사자",Set.of(AdminPermission.REVIEW));
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);
        r.add("spring.datasource.password",POSTGRES::getPassword);r.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
        r.add("spring.flyway.enabled",()->true);r.add("spring.flyway.locations",()->"classpath:db/migration");
        r.add("spring.jpa.hibernate.ddl-auto",()->"validate");
    }
    @TestConfiguration static class Config { @Bean @Primary MutableClock identityClock(){return new MutableClock();} }
    static class MutableClock extends Clock {
        final AtomicReference<Instant> now=new AtomicReference<>(NOW);
        void set(Instant value){now.set(value);}
        @Override public ZoneId getZone(){return ZoneOffset.UTC;}
        @Override public Clock withZone(ZoneId z){return Clock.fixed(instant(),z);}
        @Override public Instant instant(){return now.get();}
    }
    @Autowired JdbcTemplate jdbc; @Autowired PlatformTransactionManager manager; @Autowired MutableClock clock;
    @Autowired IdentityVerificationFlow flow; @Autowired IdentityVerificationSettings settings;
    @Autowired VerifiedNameCipher cipher; @Autowired ResidenceEvidenceProperties evidence;
    @Autowired ObjectProvider<VerifiedIdentityProvider> providers;
    @Autowired MemberDataPurgeRepository memberPurge;
    @Autowired MockMvc mvc;
    @MockitoBean VerifiedIdentityProvider provider; @MockitoBean RefreshTokenStore refreshTokens;
    @MockitoBean AdminSessionStore sessions; @MockitoBean AdminAccountRepository admins;
    // Only the timer entry is mocked; purgeDue() is exercised against the real DB/clock below.
    @MockitoBean IdentityVerificationCleanup timer;
    @BeforeEach void seed() {
        jdbc.update("DELETE FROM identity_verification_access");jdbc.update("DELETE FROM identity_verification_request");
        jdbc.update("INSERT INTO admin_account(id,login_id,password_hash,name) VALUES(7,'test-reviewer','unused','심사자'),(8,'other-reviewer','unused','다른심사자') ON CONFLICT(id) DO NOTHING");
        clock.set(NOW);when(provider.code()).thenReturn("PORTONE_V2_LIVE");
        when(provider.lookupIdentity(anyString())).thenAnswer(a->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return success(a.getArgument(0),clock.instant(),"PORTONE_V2_LIVE");
        });
    }
    long member(){String u=UUID.randomUUID().toString();return jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES(?,?) RETURNING id",Long.class,u+"@test.invalid","test-"+u.substring(0,8));}
    TransactionTemplate tx(){return new TransactionTemplate(manager);}
    IdentityVerificationFlow second(IdentityVerificationSettings config){return new IdentityVerificationFlow(jdbc,manager,clock,config,providers,cipher,evidence);}
    VerifiedIdentityProvider.IdentityResult success(String ref,Instant at,String code){return new VerifiedIdentityProvider.IdentityResult(new LookupResult(code,ref,ProviderStatus.SUCCEEDED,at),NAME);}
    UUID verified(long member){var started=flow.start(member,START);assertThat(flow.complete(member,started.requestId()).status()).isEqualTo("VERIFIED");return started.requestId();}
    String name(UUID id){return jdbc.queryForObject("SELECT name_ciphertext FROM identity_verification_request WHERE id=?",String.class,id);}
    @Test void startIsMemberBoundIdempotentAndNeverStoresPlainName() {
        long m=member();var start=flow.start(m,START);
        assertThat(start.expiresAt()).isEqualTo(NOW.plusSeconds(600));assertThat(start.mode()).isEqualTo(Mode.LIVE);
        assertThat(second(settings).start(m,START).requestId()).isEqualTo(start.requestId());
        assertThat(flow.complete(m,start.requestId()).status()).isEqualTo("VERIFIED");
        assertThat(name(start.requestId())).isNotNull().doesNotContain(NAME);
        assertThat(flow.status(m,start.requestId()).toString()).doesNotContain(NAME);
        assertThatThrownBy(()->flow.status(member(),start.requestId())).isInstanceOf(BusinessException.class);
        assertThat(flow.complete(m,start.requestId()).status()).isEqualTo("VERIFIED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_request WHERE member_id=?",Integer.class,m)).isEqualTo(1);
    }
    @Test void onlyOneApplicationCanConsumeAndCallerRollbackRestoresUnusedResult() {
        long m=member();UUID id=verified(m), app=UUID.randomUUID();
        assertThatThrownBy(()->flow.claimForResidence(m,id,app)).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(()->tx().execute(s->{flow.claimForResidence(m,id,app);throw new IllegalStateException("synthetic caller rollback");})).isInstanceOf(IllegalStateException.class);
        assertThat(flow.status(m,id).status()).isEqualTo("VERIFIED");
        var claim=tx().execute(s->flow.claimForResidence(m,id,app));
        assertThat(claim.applicationId()).isEqualTo(app);
        var replay=tx().execute(s->second(settings).claimForResidence(m,id,app));assertThat(replay).isEqualTo(claim);
        assertThatThrownBy(()->tx().execute(s->flow.claimForResidence(m,id,UUID.randomUUID()))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx().execute(s->flow.claimForResidence(member(),id,UUID.randomUUID()))).isInstanceOf(BusinessException.class);
    }
    @Test void twoServiceInstancesCannotConsumeForDifferentApplications() throws Exception {
        long m=member();UUID id=verified(m);var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try {
            Callable<Boolean> claim=()->{gate.await();try{tx().execute(s->second(settings).claimForResidence(m,id,UUID.randomUUID()));return true;}catch(BusinessException expected){return false;}};
            var a=pool.submit(claim);var b=pool.submit(claim);gate.countDown();
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_request WHERE id=? AND status='CLAIMED'",Integer.class,id)).isEqualTo(1);
        } finally{pool.shutdownNow();}
    }
    @Test void cancellationDuringNetworkLookupIsNotBlockedAndLateSuccessCannotResurrect() throws Exception {
        long m=member();UUID id=flow.start(m,START).requestId();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(provider.lookupIdentity(anyString())).thenAnswer(a->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();entered.countDown();release.await(8,TimeUnit.SECONDS);return success(a.getArgument(0),NOW,"PORTONE_V2_LIVE");});
        var pool=Executors.newSingleThreadExecutor();
        try {
            var future=pool.submit(()->second(settings).complete(m,id));assertThat(entered.await(3,TimeUnit.SECONDS)).isTrue();
            assertTimeoutPreemptively(Duration.ofSeconds(3),()->assertThat(flow.cancel(m,id).status()).isEqualTo("CANCELLED"));
            release.countDown();assertThat(future.get(5,TimeUnit.SECONDS).status()).isEqualTo("CANCELLED");assertThat(name(id)).isNull();
        } finally{release.countDown();pool.shutdownNow();}
    }
    @Test void exactExpiryLateLookupWrongReferenceAndTestModeCannotVerifyOrConsume() {
        long m=member();UUID expired=verified(m);clock.set(NOW.plusSeconds(600));
        assertThat(flow.status(m,expired).status()).isEqualTo("EXPIRED");assertThat(name(expired)).isNull();
        clock.set(NOW);UUID late=flow.start(member(),START).requestId();
        long owner=jdbc.queryForObject("SELECT member_id FROM identity_verification_request WHERE id=?",Long.class,late);
        when(provider.lookupIdentity(anyString())).thenAnswer(a->{clock.set(NOW.plusSeconds(600));return success(a.getArgument(0),NOW,"PORTONE_V2_LIVE");});
        assertThat(flow.complete(owner,late).status()).isEqualTo("EXPIRED");assertThat(name(late)).isNull();
        clock.set(NOW);long other=member();UUID bad=flow.start(other,START).requestId();
        doReturn(success("different-reference",NOW,"PORTONE_V2_LIVE")).when(provider).lookupIdentity(anyString());
        assertThat(flow.complete(other,bad).status()).isEqualTo("FAILED");
        when(provider.lookupIdentity(anyString())).thenAnswer(a->success(a.getArgument(0),NOW,"PORTONE_V2_LIVE"));
        long testMember=member();UUID testResult=verified(testMember);
        jdbc.update("UPDATE identity_verification_request SET mode='TEST' WHERE id=?",testResult);
        assertThatThrownBy(()->tx().execute(s->flow.claimForResidence(testMember,testResult,UUID.randomUUID()))).isInstanceOf(BusinessException.class);
    }
    @Test void reviewerAuditIsRequiredAndNameExpiresThirtyDaysAfterFirstDecisionEvenWithApiOff() {
        long m=member();UUID id=verified(m),app=UUID.randomUUID();tx().execute(s->flow.claimForResidence(m,id,app));
        assertThatThrownBy(()->flow.verifiedName(new AdminPrincipal(8L,"other-reviewer","다른심사자",Set.of(AdminPermission.REVIEW)),id)).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_access WHERE action='DENIED'",Integer.class)).isEqualTo(1);
        assertThat(flow.verifiedName(REVIEWER,id).name()).isEqualTo(NAME);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_access WHERE action='VIEWED'",Integer.class)).isEqualTo(1);
        jdbc.execute("ALTER TABLE identity_verification_access ADD CONSTRAINT synthetic_audit_failure CHECK(action='DENIED') NOT VALID");
        try{assertThatThrownBy(()->flow.verifiedName(REVIEWER,id)).isInstanceOf(RuntimeException.class);}
        finally{jdbc.execute("ALTER TABLE identity_verification_access DROP CONSTRAINT synthetic_audit_failure");}
        tx().executeWithoutResult(s->flow.finalizeResidence(app,NOW));clock.set(NOW.plusSeconds(100));
        tx().executeWithoutResult(s->flow.finalizeResidence(app,clock.instant()));
        assertThat(jdbc.queryForObject("SELECT destroy_after FROM identity_verification_request WHERE id=?",java.sql.Timestamp.class,id).toInstant()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        clock.set(NOW.plus(Duration.ofDays(30)));assertThatThrownBy(()->flow.verifiedName(REVIEWER,id)).isInstanceOf(BusinessException.class);
        var p=settings;var off=new IdentityVerificationSettings(p.storageEnabled(),false,p.mode(),p.storeId(),p.channelKey(),p.apiSecret(),p.consentVersion(),p.contractApproved(),p.privacyApproved(),p.backupExclusionVerified(),p.currentNameKeyId(),p.nameKeys(),p.requestTtl(),p.retentionAfterDecision(),p.cleanupInterval());
        // The denied read at the exact boundary already erased this name in its committed transaction.
        assertThat(second(off).purgeDue()).isZero();assertThat(name(id)).isNull();
        assertThatThrownBy(()->second(off).start(m,START)).isInstanceOf(BusinessException.class);
    }
    @Test void apiOffCleanupErasesUnclaimedNameAtExactExpiryWithoutAnyRead() {
        long m=member();UUID id=verified(m);clock.set(NOW.plusSeconds(600));
        var p=settings;var off=new IdentityVerificationSettings(p.storageEnabled(),false,p.mode(),p.storeId(),p.channelKey(),p.apiSecret(),p.consentVersion(),p.contractApproved(),p.privacyApproved(),p.backupExclusionVerified(),p.currentNameKeyId(),p.nameKeys(),p.requestTtl(),p.retentionAfterDecision(),p.cleanupInterval());
        assertThat(second(off).purgeDue()).isEqualTo(1);assertThat(name(id)).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM identity_verification_request WHERE id=?",String.class,id)).isEqualTo("EXPIRED");
        assertThatThrownBy(()->second(off).start(m,START)).isInstanceOf(BusinessException.class);
    }
    @Test void cancelResidenceAndMemberPurgeEraseNameWithoutDeletingAudit() {
        long m=member();UUID id=verified(m),app=UUID.randomUUID();tx().execute(s->flow.claimForResidence(m,id,app));
        flow.verifiedName(REVIEWER,id);tx().executeWithoutResult(s->flow.cancelResidence(app));assertThat(name(id)).isNull();
        assertThatThrownBy(()->flow.verifiedName(REVIEWER,id)).isInstanceOf(BusinessException.class);
        tx().executeWithoutResult(s->memberPurge.deletePersonalData(m,NOW));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_request WHERE member_id=?",Integer.class,m)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_access",Integer.class)).isGreaterThan(0);
    }
    @Test void migrationUpgradesV102WithoutChangingItsChecksumOrData() {
        String db="identity_upgrade_"+UUID.randomUUID().toString().replace("-","");jdbc.execute("CREATE DATABASE "+db);
        String url="jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+db;
        var old=Flyway.configure().dataSource(url,POSTGRES.getUsername(),POSTGRES.getPassword()).locations("classpath:db/migration").target("102").load();old.migrate();
        var template=new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(url,POSTGRES.getUsername(),POSTGRES.getPassword()));
        template.update("INSERT INTO member(email,nickname) VALUES('upgrade@test.invalid','upgrade')");
        var history=template.queryForList("SELECT version,checksum FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");
        Flyway.configure().dataSource(url,POSTGRES.getUsername(),POSTGRES.getPassword()).locations("classpath:db/migration").load().migrate();
        assertThat(template.queryForList("SELECT version,checksum FROM flyway_schema_history WHERE version<>'104' AND version IS NOT NULL ORDER BY installed_rank")).isEqualTo(history);
        assertThat(template.queryForObject("SELECT count(*) FROM member WHERE nickname='upgrade'",Integer.class)).isEqualTo(1);
        assertThat(template.queryForObject("SELECT to_regclass('identity_verification_request') IS NOT NULL",Boolean.class)).isTrue();
    }
    @Test void databaseRejectsVerifiedNameWithoutExpiryAndConflictingOpenRequest() {
        long m=member();
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO identity_verification_request(id,member_id,mode,status,consent_version,created_at,expires_at,verified_at,name_ciphertext)
            VALUES(?,?,'LIVE','VERIFIED','test',?,?,?,'synthetic-ciphertext')
            """,UUID.randomUUID(),m,java.sql.Timestamp.from(NOW),java.sql.Timestamp.from(NOW.plusSeconds(600)),java.sql.Timestamp.from(NOW)))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        flow.start(m,START);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO identity_verification_request(id,member_id,mode,status,consent_version,created_at,expires_at,destroy_after)
            VALUES(?,?,'LIVE','PENDING','test',?,?,?)
            """,UUID.randomUUID(),m,java.sql.Timestamp.from(NOW),java.sql.Timestamp.from(NOW.plusSeconds(600)),java.sql.Timestamp.from(NOW.plusSeconds(600))))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void logicalDumpRestoresSchemaAndAuditButCannotResurrectIdentityNames() throws Exception {
        long m=member();UUID id=verified(m),app=UUID.randomUUID();tx().execute(s->flow.claimForResidence(m,id,app));
        flow.verifiedName(REVIEWER,id);
        String database="identity_restore_"+UUID.randomUUID().toString().replace("-","");
        var dump=POSTGRES.execInContainer("pg_dump","-U",POSTGRES.getUsername(),"-d",POSTGRES.getDatabaseName(),"-Fc","--no-owner","--no-acl",
                "--exclude-table-data=public.identity_verification_request","-f","/tmp/identity-no-names.dump");
        assertThat(dump.getExitCode()).as("isolated dump").isZero();
        assertThat(POSTGRES.execInContainer("createdb","-U",POSTGRES.getUsername(),database).getExitCode()).isZero();
        assertThat(POSTGRES.execInContainer("pg_restore","-U",POSTGRES.getUsername(),"-d",database,"--no-owner","--no-acl","--exit-on-error","/tmp/identity-no-names.dump").getExitCode()).isZero();
        var restored=new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                "jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+database,POSTGRES.getUsername(),POSTGRES.getPassword()));
        assertThat(restored.queryForObject("SELECT count(*) FROM identity_verification_request",Integer.class)).isZero();
        assertThat(restored.queryForObject("SELECT count(*) FROM identity_verification_access",Integer.class)).isEqualTo(1);
        assertThat(restored.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name='identity_verification_request' AND column_name='name_ciphertext'",Integer.class)).isEqualTo(1);
    }
    @Test void adminReadAtUnclaimedExpiryCommitsExpiredStateErasureAndDeniedAudit() throws Exception {
        long m=member();UUID id=verified(m);clock.set(NOW.plusSeconds(600));
        adminSession(7L,Set.of(AdminPermission.REVIEW));
        mvc.perform(post(namePath(id)).cookie(new Cookie("SSBP_ADMIN_SESSION","session"),new Cookie("XSRF-TOKEN","csrf"))
                .header("X-XSRF-TOKEN","csrf"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_NOT_FOUND"));
        assertThat(name(id)).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM identity_verification_request WHERE id=?",String.class,id)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_access WHERE request_id=? AND action='DENIED'",Integer.class,id)).isEqualTo(1);
    }
    @Test void authenticatedAdminWithoutReviewPermissionIsDeniedAndDurablyAudited() throws Exception {
        long m=member();UUID id=verified(m),app=UUID.randomUUID();tx().execute(s->flow.claimForResidence(m,id,app));
        adminSession(8L,Set.of(AdminPermission.BM));
        mvc.perform(post(namePath(id)).cookie(new Cookie("SSBP_ADMIN_SESSION","session"),new Cookie("XSRF-TOKEN","csrf"))
                .header("X-XSRF-TOKEN","csrf")).andExpect(status().isForbidden());
        assertThat(name(id)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_access WHERE request_id=? AND admin_id=8 AND action='DENIED'",Integer.class,id)).isEqualTo(1);
    }
    @Test void temporaryProviderOutageLeavesPendingUntilRetryOrExactExpiry() {
        long m=member();UUID id=flow.start(m,START).requestId();
        doThrow(new IllegalStateException("synthetic unavailable")).when(provider).lookupIdentity(anyString());
        assertThatThrownBy(()->flow.complete(m,id)).isInstanceOfSatisfying(BusinessException.class,
                e->assertThat(e.getErrorCode()).isEqualTo(com.ssafy.ssabangpalbang.global.error.ErrorCode.IDENTITY_VERIFICATION_UNAVAILABLE));
        assertThat(flow.status(m,id).status()).isEqualTo("PENDING");assertThat(name(id)).isNull();
        doAnswer(a->success(a.getArgument(0),clock.instant(),"PORTONE_V2_LIVE")).when(provider).lookupIdentity(anyString());
        assertThat(flow.complete(m,id).status()).isEqualTo("VERIFIED");
        long other=member();UUID expired=flow.start(other,START).requestId();
        doThrow(new IllegalStateException("synthetic unavailable")).when(provider).lookupIdentity(anyString());
        assertThatThrownBy(()->flow.complete(other,expired)).isInstanceOf(BusinessException.class);
        clock.set(NOW.plusSeconds(600));assertThat(flow.complete(other,expired).status()).isEqualTo("EXPIRED");assertThat(name(expired)).isNull();
    }
    @Test void membershipWithdrawalDuringLookupCannotPersistLateSuccess() throws Exception {
        long m=member();UUID id=flow.start(m,START).requestId();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        doAnswer(a->{entered.countDown();release.await(8,TimeUnit.SECONDS);return success(a.getArgument(0),NOW,"PORTONE_V2_LIVE");}).when(provider).lookupIdentity(anyString());
        var pool=Executors.newSingleThreadExecutor();
        try {
            var lookup=pool.submit(()->second(settings).complete(m,id));assertThat(entered.await(3,TimeUnit.SECONDS)).isTrue();
            assertTimeoutPreemptively(Duration.ofSeconds(3),()->jdbc.update("UPDATE member SET status='WITHDRAWN',deleted_at=? WHERE id=?",java.sql.Timestamp.from(NOW),m));
            release.countDown();assertThatThrownBy(()->lookup.get(5,TimeUnit.SECONDS)).hasCauseInstanceOf(BusinessException.class);
            assertThat(name(id)).isNull();
        } finally {release.countDown();pool.shutdownNow();}
    }
    @Test void twoCompletionsCommitOneVerifiedResultWithoutLosingEitherCaller() throws Exception {
        long m=member();UUID id=flow.start(m,START).requestId();var entered=new CountDownLatch(2);var release=new CountDownLatch(1);
        doAnswer(a->{entered.countDown();release.await(8,TimeUnit.SECONDS);return success(a.getArgument(0),NOW,"PORTONE_V2_LIVE");}).when(provider).lookupIdentity(anyString());
        var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->second(settings).complete(m,id));var second=pool.submit(()->second(settings).complete(m,id));
            assertThat(entered.await(3,TimeUnit.SECONDS)).isTrue();release.countDown();
            assertThat(first.get(5,TimeUnit.SECONDS).status()).isEqualTo("VERIFIED");assertThat(second.get(5,TimeUnit.SECONDS).status()).isEqualTo("VERIFIED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_verification_request WHERE id=? AND status='VERIFIED'",Integer.class,id)).isEqualTo(1);
        } finally {release.countDown();pool.shutdownNow();}
    }
    String namePath(UUID id){return "/api/v1/admin/review/identity-verifications/"+id+"/verified-name";}
    void adminSession(long id,Set<AdminPermission> permissions){
        when(sessions.touch("session")).thenReturn(Optional.of(id));
        var account=AdminAccount.create("reviewer","unused","합성관리자",permissions);
        ReflectionTestUtils.setField(account,"id",id);ReflectionTestUtils.setField(account,"status",AdminAccountStatus.ACTIVE);
        when(admins.findById(id)).thenReturn(Optional.of(account));
    }
}
