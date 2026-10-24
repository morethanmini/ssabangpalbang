package com.ssafy.ssabangpalbang.advertising;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessStatusChangeRequest;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers
@org.springframework.test.context.ActiveProfiles("campaign-test")
@SpringBootTest(classes=CampaignServiceTestSupport.TestApplication.class,properties={
        "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
class PresaleCampaignPostgresTest extends CampaignServiceTestSupport {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void approvedCampaignDetailAndListReflectBusinessTypeChangeOrDeletion(boolean deleted) {
        var pending=pending();var approved=service.review(pending.campaignId(),review(pending));
        assertThat(approved.eligibility().blockers()).doesNotContain("BUSINESS_INELIGIBLE");
        var business=businessService.get(businessId);
        if(deleted)businessService.delete(businessId,new com.ssafy.ssabangpalbang.business.dto.request.BusinessDeleteRequest(business.version(),"운영 종료"));
        else businessService.update(businessId,new com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest(business.version(),
                new com.ssafy.ssabangpalbang.business.dto.BusinessDetails(com.ssafy.ssabangpalbang.business.domain.BusinessType.MOVING_PARTNER,
                        "업체 유형 수정",null,"담당자","01012345678",null)));
        var detail=service.get(approved.campaignId());
        assertThat(detail.eligibility().blockers()).contains("BUSINESS_INELIGIBLE");
        assertThat(detail.eligibility().displayEligible()).isFalse();
        var listed=service.list(0,100).items().stream().filter(c->c.campaignId().equals(approved.campaignId())).findFirst().orElseThrow();
        assertThat(listed.eligibility().blockers()).contains("BUSINESS_INELIGIBLE");
        assertThat(listed.externalDisplayEnabled()).isFalse();
    }
    @Test void legacyBusinessKeepsMemberHistoryAndCannotBecomeAdminReplay() {
        var request = new com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest(UUID.randomUUID(),
                new com.ssafy.ssabangpalbang.business.dto.BusinessDetails(
                        com.ssafy.ssabangpalbang.business.domain.BusinessType.DEVELOPER_ADVERTISER,
                        "이력 업체",null,"담당자","01012345678",null));
        var original = businessService.create(request).response();
        long id = original.businessId();
        jdbc.update("UPDATE business_account SET created_by_member_id=?,updated_by_member_id=?,created_by_admin_id=NULL,updated_by_admin_id=NULL WHERE id=?",adminId,adminId,id);
        jdbc.update("UPDATE business_audit_log SET actor_member_id=?,actor_admin_id=NULL WHERE business_id=?",adminId,id);
        var legacy = businessService.get(id);
        assertThat(legacy.createdByAdminId()).isNull();
        assertThat(legacy.legacyActorHistory()).isTrue();
        var changed = businessService.update(id,new com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest(legacy.version(),request.details()));
        assertThat(changed.updatedByAdminId()).isEqualTo(adminId);
        assertThat(changed.createdByAdminId()).isNull();
        assertThat(changed.legacyActorHistory()).isTrue();
        assertThat(jdbc.queryForMap("SELECT created_by_member_id,updated_by_member_id FROM business_account WHERE id=?",id))
                .containsEntry("created_by_member_id",adminId).containsEntry("updated_by_member_id",adminId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id=? AND actor_member_id=? AND actor_admin_id IS NULL",Long.class,id,adminId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id=? AND actor_admin_id=? AND actor_member_id IS NULL",Long.class,id,adminId)).isEqualTo(1);
        var fresh = businessService.create(request);
        assertThat(fresh.alreadyCreated()).isFalse();
        assertThat(fresh.response().businessId()).isNotEqualTo(id);
        assertThat(fresh.response().legacyActorHistory()).isFalse();
        assertThat(businessService.create(request).alreadyCreated()).isTrue();
        actor.set(newAdmin());
        assertThat(businessService.create(request).response().businessId()).isNotIn(id,fresh.response().businessId());
    }

    @Test void legacyCampaignPreservesRevisionAndAuditWhileNewEditsUseRealAdmin() {
        var request = request();
        long id = service.create(request).response().campaignId();
        jdbc.update("UPDATE presale_campaign SET created_by_member_id=?,updated_by_member_id=?,created_by_admin_id=NULL,updated_by_admin_id=NULL WHERE id=?",adminId,adminId,id);
        jdbc.update("UPDATE presale_campaign_revision SET created_by_member_id=?,created_by_admin_id=NULL WHERE campaign_id=?",adminId,id);
        jdbc.update("UPDATE presale_campaign_audit SET actor_member_id=?,actor_admin_id=NULL WHERE campaign_id=?",adminId,id);
        String oldJson = jdbc.queryForObject("SELECT details::text FROM presale_campaign_revision WHERE campaign_id=?",String.class,id);
        var legacy = service.get(id);
        assertThat(legacy.createdByAdminId()).isNull();
        assertThat(legacy.legacyActorHistory()).isTrue();
        var changed = service.update(id,new CampaignUpdateRequest(legacy.version(),CampaignFixtures.details(b->b.title="관리자 수정"),"정상 수정"));
        assertThat(changed.updatedByAdminId()).isEqualTo(adminId);
        assertThat(changed.createdByAdminId()).isNull();
        assertThat(changed.legacyActorHistory()).isTrue();
        assertThat(jdbc.queryForObject("SELECT details::text FROM presale_campaign_revision WHERE campaign_id=? AND revision=1",String.class,id)).isEqualTo(oldJson);
        assertThat(jdbc.queryForObject("SELECT created_by_member_id FROM presale_campaign_revision WHERE campaign_id=? AND revision=1",Long.class,id)).isEqualTo(adminId);
        assertThat(jdbc.queryForObject("SELECT created_by_admin_id FROM presale_campaign_revision WHERE campaign_id=? AND revision=2",Long.class,id)).isEqualTo(adminId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_audit WHERE campaign_id=? AND actor_member_id=? AND actor_admin_id IS NULL",Long.class,id,adminId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_audit WHERE campaign_id=? AND actor_admin_id=? AND actor_member_id IS NULL",Long.class,id,adminId)).isEqualTo(1);
        var fresh = service.create(request);
        assertThat(fresh.alreadyCreated()).isFalse();
        assertThat(fresh.response().campaignId()).isNotEqualTo(id);
        assertThat(fresh.response().legacyActorHistory()).isFalse();
        assertThat(service.create(request).alreadyCreated()).isTrue();
        actor.set(newAdmin());
        assertThat(service.create(request).response().campaignId()).isNotIn(id,fresh.response().campaignId());
    }
    @Container static final PostgreSQLContainer<?> POSTGRES=Be033PostgresContainerFactory.create();
    @Autowired PlatformTransactionManager txManager;
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",POSTGRES::getJdbcUrl);
        p.add("spring.datasource.username",POSTGRES::getUsername);
        p.add("spring.datasource.password",POSTGRES::getPassword);
        p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @Test void flywayPersistsJsonRevisionAndExactReplay() {
        var req=request(); var first=service.create(req); var replay=service.create(req);
        assertThat(replay.response()).isEqualTo(first.response());
        assertThat(jdbc.queryForObject("SELECT details->>'title' FROM presale_campaign_revision WHERE campaign_id=?",String.class,
                first.response().campaignId())).isEqualTo("분양 안내");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='54' AND success",Long.class)).isEqualTo(1);
    }
    @Test void concurrentRetriesCreateOneCampaignRevisionAndAudit() throws Exception {
        var req=request();
        var result=together(()->service.create(req),()->service.create(req));
        assertThat(result).extracting(x->x.alreadyCreated()).containsExactlyInAnyOrder(false,true);
        long id=result.get(0).response().campaignId();
        assertThat(result.get(1).response().campaignId()).isEqualTo(id);
        assertThat(audits(id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_revision WHERE campaign_id=?",Long.class,id)).isEqualTo(1);
    }
    @Test void databaseEnforcesUniqueKeysForeignKeysVersionsAndReasons() {
        var req=request(); long id=service.create(req).response().campaignId();
        assertThatThrownBy(()->jdbc.update("""
                INSERT INTO presale_campaign(business_id,created_by_admin_id,updated_by_admin_id,client_request_id,
                request_fingerprint,status,current_revision,row_version,created_at,updated_at)
                VALUES (?,?,?,?,?,'DRAFT',1,0,now(),now())
                """,businessId,adminId,adminId,req.clientRequestId(),"a".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class);
        for(String change:List.of("row_version=-1","current_revision=0","approved_revision=999","status='BAD'",
                "deleted_at=now()","business_id=9223372036854775807")) {
            assertThatThrownBy(()->jdbc.update("UPDATE presale_campaign SET "+change+" WHERE id=?",id))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(()->jdbc.update("""
                INSERT INTO presale_campaign_revision(campaign_id,revision,details,created_by_admin_id,created_at)
                VALUES (?,1,'{}'::jsonb,?,now())
                """,id,adminId)).isInstanceOf(DataIntegrityViolationException.class);
        for(long campaign:List.of(id,Long.MAX_VALUE)) {
            assertThatThrownBy(()->jdbc.update("""
                    INSERT INTO presale_campaign_audit(campaign_id,revision,campaign_version,actor_admin_id,action,
                    to_status,reason,created_at) VALUES (?,1,0,?,'CREATE_CAMPAIGN','DRAFT',?,now())
                    """,campaign,adminId,campaign==id ? " " : "유효한 사유")).isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThat(audits(id)).isEqualTo(1);
    }
    @Test void databaseAuditFailureRollsBackCreateRevisionApprovalStatusAndDelete() {
        var c=pending(); long id=c.campaignId();
        long before=jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign",Long.class);
        jdbc.execute("""
                CREATE FUNCTION fail_campaign_audit() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'campaign audit failure'; END; $$
                """);
        try {
            jdbc.execute("CREATE TRIGGER fail_campaign_audit BEFORE INSERT ON presale_campaign_audit FOR EACH ROW EXECUTE FUNCTION fail_campaign_audit()");
            assertThatThrownBy(()->service.create(request())).hasStackTraceContaining("campaign audit failure");
            assertThatThrownBy(()->service.update(id,new CampaignUpdateRequest(c.version(),CampaignFixtures.complete(),"수정")))
                    .hasStackTraceContaining("campaign audit failure");
            assertThatThrownBy(()->service.review(id,review(c))).hasStackTraceContaining("campaign audit failure");
            assertThatThrownBy(()->service.changeStatus(id,new CampaignStatusRequest(c.version(),CampaignStatus.DRAFT,"보완")))
                    .hasStackTraceContaining("campaign audit failure");
            assertThatThrownBy(()->service.delete(id,new CampaignDeleteRequest(c.version(),"삭제")))
                    .hasStackTraceContaining("campaign audit failure");
            assertThat(service.get(id)).isEqualTo(c);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign",Long.class)).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_revision WHERE campaign_id=?",Long.class,id)).isEqualTo(1);
            assertThat(audits(id)).isEqualTo(2);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS fail_campaign_audit ON presale_campaign_audit");
            jdbc.execute("DROP FUNCTION fail_campaign_audit()");
        }
    }
    @Test void competingUpdateAndReviewHaveOnlyOneWinner() throws Exception {
        var c=pending(); long other=newAdmin();
        var results=together(()->outcome(adminId,()->service.update(c.campaignId(),
                new CampaignUpdateRequest(c.version(),CampaignFixtures.details(b->b.title="편집 승자"),"편집"))),
                ()->outcome(other,()->service.review(c.campaignId(),review(c))));
        assertThat(results).containsExactlyInAnyOrder("changed","conflict");
        var current=service.get(c.campaignId());
        assertThat(current.version()).isEqualTo(2);
        assertThat(audits(c.campaignId())).isEqualTo(3);
        if(current.status()==CampaignStatus.DRAFT) {
            assertThat(current.revision()).isEqualTo(2); assertThat(current.approvedRevision()).isNull();
        } else {
            assertThat(current.status()).isEqualTo(CampaignStatus.APPROVED); assertThat(current.approvedRevision()).isEqualTo(1);
        }
    }
    @Test void businessPauseCommittedBeforeReviewPreventsApproval() throws Exception {
        var c=pending(); long other=newAdmin();
        CountDownLatch paused=new CountDownLatch(1),started=new CountDownLatch(1);
        var results=together(()->new TransactionTemplate(txManager).execute(tx->{
            actor.set(other);
            businessService.changeStatus(businessId,new BusinessStatusChangeRequest(2L,BusinessStatus.SUSPENDED,"먼저 중지"));
            paused.countDown();
            await(started); return "paused";
        }),()->{
            await(paused); started.countDown();
            try { service.review(c.campaignId(),review(c)); return "approved"; }
            catch(BusinessException e) {
                assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE); return "blocked";
            }
        });
        assertThat(results).containsExactly("paused","blocked");
        assertThat(service.get(c.campaignId()).status()).isEqualTo(CampaignStatus.PENDING_REVIEW);
        assertThat(audits(c.campaignId())).isEqualTo(2);
    }
    private String outcome(long who,Runnable action) {
        actor.set(who);
        try { action.run(); return "changed"; }
        catch(BusinessException e) {
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CAMPAIGN_VERSION_CONFLICT); return "conflict";
        }
    }
    private static void await(CountDownLatch latch) {
        try { assertThat(latch.await(10,TimeUnit.SECONDS)).isTrue(); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }
    private <T> List<T> together(Callable<T> one,Callable<T> two) throws Exception {
        var pool=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);
        try {
            var a=pool.submit(()->{actor.set(adminId); try {ready.countDown();await(go);return one.call();} finally{actor.remove();}});
            var b=pool.submit(()->{actor.set(adminId); try {ready.countDown();await(go);return two.call();} finally{actor.remove();}});
            await(ready);go.countDown();
            return List.of(a.get(25,TimeUnit.SECONDS),b.get(25,TimeUnit.SECONDS));
        } finally {go.countDown();pool.shutdownNow();assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue();}
    }
}
