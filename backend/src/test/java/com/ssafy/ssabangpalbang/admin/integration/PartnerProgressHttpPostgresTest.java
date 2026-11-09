package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real migrated PostgreSQL, app JWT, admin cookies, CSRF and persisted progress facts. */
@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true",
    "app.inquiry.enabled=true","app.inquiry.cleanup-enabled=true","app.inquiry.evidence-retention-days=30",
    "app.inquiry.consent-version=synthetic-v1","app.inquiry.consent-notice=synthetic approved notice",
    "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "app.inquiry.qualification-enabled=true","app.inquiry.qualification-policy-version=synthetic-q1"})
@Import({InquiryWorkflowService.class,InquiryMetricRecorder.class,InquiryCipher.class,CurrentInquiryRecipientAccess.class,
    InquiryWorkflowController.class,AdminInquiryWorkflowController.class,InquiryPolicy.Registration.class,
    ServiceMetricsService.class,MetricsPolicy.Registration.class,PartnerProgressService.class,
    PartnerProgressController.class,PartnerProgressAdminController.class})
class PartnerProgressHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @org.springframework.beans.factory.annotation.Autowired InquiryWorkflowService inquiryWorkflow;
    @org.springframework.beans.factory.annotation.Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    static final String APP="/api/v1/advertising/inquiries/", ADMIN="/api/v1/admin/bm/inquiries/";
    record Fixture(AdminCookies cookies,long business,long member,String bearer,UUID id) {}
    Fixture fixture()throws Exception {
        var c=loginBm();
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,
            UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        long business=jdbc.queryForObject("""
            INSERT INTO business_account(business_type,business_name,contact_name,contact_phone,status,
            created_by_member_id,updated_by_member_id,client_request_id,request_fingerprint,row_version,created_at,updated_at)
            VALUES ('MOVING_PARTNER','synthetic','synthetic','01000000000','ACTIVE',?,?,?,repeat('a',64),0,now(),now()) RETURNING id
            """,Long.class,member,member,UUID.randomUUID());
        String token=UUID.randomUUID().toString();when(appTokens.parseAccessToken(token)).thenReturn(member);
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO bm_inquiry(id,member_id,request_id,recipient_business_id,kind,resource_id,consent_version,
            consented_at,received_at,updated_at,contact_ciphertext,fingerprint,evidence_retention_days,
            contact_status,delivery_status,delivered_at,acceptance_status,accepted_at)
            VALUES (?,?,?,?,'MOVING',999,'synthetic-v1',now(),now(),now(),'synthetic-encrypted-contact',repeat('a',64),30,
            'REACHABLE','DELIVERED',now(),'ACCEPTED',now())
            """,id,member,UUID.randomUUID(),business);
        return new Fixture(c,business,member,"Bearer "+token,id);
    }
    ObjectNode action(Fixture f,long version,String name){return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString())
        .put("version",version).put("action",name).put("recipientBusinessId",f.business()).put("confirmed",true);}
    JsonNode admin(Fixture f,ObjectNode a)throws Exception {return data(mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
        .content(a.toString())).andExpect(status().isOk()).andReturn());}
    JsonNode own(Fixture f,ObjectNode a)throws Exception {return data(mvc.perform(post(APP+f.id()+"/partner-progress/actions")
        .header("Authorization",f.bearer()).contentType("application/json").content(a.toString())).andExpect(status().isOk()).andReturn());}
    long version(JsonNode v){return v.path("inquiry").path("version").asLong();}
    JsonNode contract(Fixture f)throws Exception {
        var v=admin(f,action(f,0,"START_CONSULTING"));
        return admin(f,action(f,version(v),"RECORD_CONTRACT").put("evidenceReference",UUID.randomUUID().toString()));
    }
    JsonNode completed(Fixture f)throws Exception {
        var v=contract(f);
        v=admin(f,action(f,version(v),"RECORD_PARTNER_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()));
        v=own(f,action(f,version(v),"CONFIRM_COMPLETE"));
        return admin(f,action(f,version(v),"APPROVE_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()));
    }

    @Test void completionRequiresBothPartiesAndSeparateOperatorReview()throws Exception {
        var f=fixture();var v=contract(f);
        v=admin(f,action(f,version(v),"RECORD_PARTNER_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()));
        assertThat(v.path("completionEligible").asBoolean()).isFalse();
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
            .content(action(f,version(v),"APPROVE_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()).toString()))
            .andExpect(status().isConflict());
        v=own(f,action(f,version(v),"CONFIRM_COMPLETE"));assertThat(v.path("completionEligible").asBoolean()).isFalse();
        v=admin(f,action(f,version(v),"APPROVE_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()));
        assertThat(v.path("stage").asText()).isEqualTo("COMPLETED");
        assertThat(v.path("completionEligible").asBoolean()).isTrue();
        assertThat(v.path("inquiry").path("lifecycle").asText()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,f.id())).isNull();
        var response=mvc.perform(get(APP+f.id()+"/partner-progress").header("Authorization",f.bearer()))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("01000000000","synthetic-encrypted-contact","actorAdminId","actorMemberId");
        assertThat(response).contains("ADMIN_MANUAL","RECIPIENT","MEMBER");
    }
    @Test void ownershipRecipientRolesAndCsrfAreNotBypassed()throws Exception {
        var f=fixture();var other=fixture();
        mvc.perform(get(APP+f.id()+"/partner-progress").header("Authorization",other.bearer())).andExpect(status().isNotFound());
        mvc.perform(get(APP+f.id()+"/partner-progress")).andExpect(status().isUnauthorized());
        mvc.perform(post(APP+f.id()+"/partner-progress/actions").header("Authorization",f.bearer()).contentType("application/json")
            .content(action(f,0,"APPROVE_COMPLETE").toString())).andExpect(status().isForbidden());
        mvc.perform(post(ADMIN+f.id()+"/partner-progress/actions").secure(true).cookie(f.cookies().session()).contentType("application/json")
            .content(action(f,0,"START_CONSULTING").toString())).andExpect(status().isForbidden());
        mvc.perform(get(ADMIN+f.id()+"/partner-progress").header("Authorization",f.bearer()).header("X-Admin-Id",adminId))
            .andExpect(status().isUnauthorized());
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
            .content(action(f,0,"START_CONSULTING").put("recipientBusinessId",other.business()).toString())).andExpect(status().isBadRequest());
    }
    @Test void purposeCompletedAloneDoesNotClaimServiceCompletion()throws Exception {
        var f=fixture();
        mvc.perform(write(post(ADMIN+f.id()+"/actions"),f.cookies()).content(action(f,0,"PURPOSE_COMPLETED").toString())).andExpect(status().isOk());
        mvc.perform(get(APP+f.id()+"/partner-progress").header("Authorization",f.bearer())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.stage").value("PENDING")).andExpect(jsonPath("$.data.completionEligible").value(false));
    }
    @Test void bodyBoundReplayIsOneFactAndStaleVersionNeverAdvances()throws Exception {
        var f=fixture();var a=action(f,0,"START_CONSULTING");var first=admin(f,a);var second=admin(f,a);
        assertThat(version(first)).isEqualTo(version(second));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=? AND action='START_CONSULTING'",Long.class,f.id())).isEqualTo(1);
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
            .content(action(f,0,"RECORD_CONTRACT").put("evidenceReference",UUID.randomUUID().toString()).toString())).andExpect(status().isConflict());
        a.put("action","RECORD_CONTRACT").put("evidenceReference",UUID.randomUUID().toString());
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies()).content(a.toString())).andExpect(status().isConflict());
    }
    @Test void rejectionAfterCompletionBlocksQualificationAndKeepsHistoricalEvidence()throws Exception {
        var f=fixture();var v=completed(f);
        jdbc.update("UPDATE bm_inquiry SET validity_status='VALID',qualification_policy_version='synthetic-q1',reviewed_at=now(),qualified_at=now() WHERE id=?",f.id());
        v=own(f,action(f,version(v),"REJECT_COMPLETE").put("reasonCode","COMPLETION_MISMATCH"));
        assertThat(v.path("billingHold").asBoolean()).isTrue();assertThat(v.path("completionEligible").asBoolean()).isFalse();
        mvc.perform(get(APP+f.id()).header("Authorization",f.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.data.billingCandidate").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=? AND action='APPROVE_COMPLETE'",Long.class,f.id())).isEqualTo(1);
    }
    @Test void cancelledInquiryCannotReceiveLateCompletionClaim()throws Exception {
        var f=fixture();var v=contract(f);v=own(f,action(f,version(v),"CANCEL").put("reasonCode","USER_CANCELLED"));
        assertThat(v.path("stage").asText()).isEqualTo("CANCELLED");
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
            .content(action(f,version(v),"RECORD_PARTNER_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()).toString()))
            .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,f.id())).isNull();
    }
    @Test void evidenceAndActionSpecificFieldsAreMandatoryAndPresaleIsNotPartner()throws Exception {
        var f=fixture();var v=admin(f,action(f,0,"START_CONSULTING"));
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
            .content(action(f,version(v),"RECORD_CONTRACT").toString())).andExpect(status().isBadRequest());
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
            .content(action(f,version(v),"START_CONSULTING").put("reasonCode","arbitrary phone or text").toString())).andExpect(status().isBadRequest());
        var nonPartner=fixture();jdbc.update("UPDATE bm_inquiry SET kind='PRESALE' WHERE id=?",nonPartner.id());
        mvc.perform(get(APP+nonPartner.id()+"/partner-progress").header("Authorization",nonPartner.bearer())).andExpect(status().isNotFound());
    }
    @Test void protectiveCancellationDoesNotNeedWorkingEncryptionOrEnabledIntake()throws Exception {
        var f=fixture();jdbc.update("UPDATE business_account SET status='SUSPENDED' WHERE id=?",f.business());
        var disabled=new InquiryPolicy(false,0,null,null,null,false);
        var service=new PartnerProgressService(jdbc,clock,disabled,inquiryWorkflow,null);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        var cancel=new PartnerProgressAction(UUID.randomUUID(),0L,f.business(),"CANCEL",true,"USER_CANCELLED",null,null);
        var result=tx.execute(s->service.ownAction(f.member(),f.id(),cancel));
        assertThat(result.stage()).isEqualTo("CANCELLED");assertThat(result.billingHold()).isTrue();
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,f.id())).isNull();
        assertThat(tx.execute(s->service.ownAction(f.member(),f.id(),cancel)).inquiry().version()).isEqualTo(result.inquiry().version());
    }
    @Test void recipientRejectionIsAnOperatorRecordedReportAndNeedsFreshConfirmations()throws Exception {
        var f=fixture();var v=completed(f);
        v=admin(f,action(f,version(v),"RECORD_PARTNER_REJECT").put("evidenceReference",UUID.randomUUID().toString())
            .put("reasonCode","SERVICE_CANCELLED"));
        assertThat(v.path("recipientConfirmation").asText()).isEqualTo("REJECTED");
        assertThat(v.path("memberConfirmation").asText()).isEqualTo("PENDING");
        assertThat(v.path("billingHold").asBoolean()).isTrue();
        assertThat(v.path("history").get(0).path("actorRole").asText()).isEqualTo("ADMIN_MANUAL");
        assertThat(v.path("history").get(0).path("subject").asText()).isEqualTo("RECIPIENT");
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies())
            .content(action(f,version(v),"APPROVE_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()).toString()))
            .andExpect(status().isConflict());
    }
    @Test void concurrentCompletionAndCancellationHaveOneWinner()throws Exception {
        var f=fixture();var v=contract(f);
        v=admin(f,action(f,version(v),"RECORD_PARTNER_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()));
        v=own(f,action(f,version(v),"CONFIRM_COMPLETE"));
        String approve=action(f,version(v),"APPROVE_COMPLETE").put("evidenceReference",UUID.randomUUID().toString()).toString();
        String cancel=action(f,version(v),"CANCEL").put("reasonCode","USER_CANCELLED").toString();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var start=new java.util.concurrent.CountDownLatch(1);
        try {
            var a=pool.submit(()->{start.await();return mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies()).content(approve)).andReturn().getResponse().getStatus();});
            var b=pool.submit(()->{start.await();return mvc.perform(post(APP+f.id()+"/partner-progress/actions").header("Authorization",f.bearer()).contentType("application/json").content(cancel)).andReturn().getResponse().getStatus();});
            start.countDown();assertThat(java.util.List.of(a.get(20,java.util.concurrent.TimeUnit.SECONDS),b.get(20,java.util.concurrent.TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200,409);
            var result=data(mvc.perform(get(APP+f.id()+"/partner-progress").header("Authorization",f.bearer())).andExpect(status().isOk()).andReturn());
            assertThat(result.path("stage").asText()).isIn("CANCELLED","COMPLETED");
            if(result.path("stage").asText().equals("CANCELLED"))assertThat(result.path("completionEligible").asBoolean()).isFalse();
        } finally {pool.shutdownNow();}
    }
    @Test void progressHistoryPagesAndForeignActorCannotReuseUuid()throws Exception {
        var f=fixture();var v=contract(f);
        var shared=action(f,version(v),"DISPUTE").put("reasonCode","CONTRACT_MISMATCH");admin(f,shared);
        mvc.perform(post(APP+f.id()+"/partner-progress/actions").header("Authorization",f.bearer()).contentType("application/json")
            .content(shared.toString())).andExpect(status().isConflict());
        for(int n=0;n<55;n++)jdbc.update("""
            INSERT INTO bm_inquiry_action(inquiry_id,request_id,actor_member_id,action,fingerprint,created_at,partner_subject)
            VALUES (?,?,?,'SYNTHETIC_HISTORY',repeat('a',64),now(),'MEMBER')
            """,f.id(),UUID.randomUUID(),f.member());
        var first=data(mvc.perform(get(APP+f.id()+"/partner-progress").header("Authorization",f.bearer())).andExpect(status().isOk()).andReturn());
        assertThat(first.path("history").size()).isEqualTo(50);long cursor=first.path("nextHistoryBeforeId").asLong();assertThat(cursor).isPositive();
        var second=data(mvc.perform(get(APP+f.id()+"/partner-progress?beforeActionId="+cursor).header("Authorization",f.bearer())).andExpect(status().isOk()).andReturn());
        assertThat(second.path("history").size()).isEqualTo(8);
        assertThat(second.path("history").get(0).path("id").asLong()).isLessThan(cursor);
        mvc.perform(get(APP+f.id()+"/partner-progress?beforeActionId=0").header("Authorization",f.bearer())).andExpect(status().isBadRequest());
    }
    @Test void evidenceHistoryUsesExistingPurgeAndDatabaseRejectsOneSidedCompletion()throws Exception {
        var f=fixture();
        assertThatThrownBy(()->jdbc.update("UPDATE bm_inquiry SET partner_stage='COMPLETED',partner_review_status='APPROVED',partner_completed_at=now() WHERE id=?",f.id()))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        var v=contract(f);v=own(f,action(f,version(v),"CANCEL").put("reasonCode","USER_CANCELLED"));
        var request=action(f,version(v),"DELETION_REQUESTED");
        var root=data(mvc.perform(write(post(ADMIN+f.id()+"/actions"),f.cookies()).content(request.toString())).andExpect(status().isOk()).andReturn());
        request=action(f,root.path("version").asLong(),"DELETION_CONFIRMED");
        mvc.perform(write(post(ADMIN+f.id()+"/actions"),f.cookies()).content(request.toString())).andExpect(status().isOk());
        jdbc.update("UPDATE bm_inquiry SET evidence_expires_at=? WHERE id=?",java.sql.Timestamp.from(clock.instant().minusSeconds(1)),f.id());
        inquiryWorkflow.expire();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE id=?",Long.class,f.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=?",Long.class,f.id())).isZero();
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"DISPUTE","REVIEW_INVALID"})
    void existingInquiryDisputeOrInvalidityAlsoHoldsApprovedService(String change)throws Exception {
        var f=fixture();var v=completed(f);
        var q=action(f,version(v),"REVIEW_VALID").put("policyVersion","synthetic-q1").put("duplicateChecked",true).put("exclusionsChecked",true);
        var root=data(mvc.perform(write(post(ADMIN+f.id()+"/actions"),f.cookies()).content(q.toString())).andExpect(status().isOk()).andReturn());
        var negative=action(f,root.path("version").asLong(),change);
        if(change.equals("REVIEW_INVALID"))negative.put("reasonCode","DUPLICATE");
        mvc.perform(write(post(ADMIN+f.id()+"/actions"),f.cookies()).content(negative.toString())).andExpect(status().isOk());
        mvc.perform(get(APP+f.id()+"/partner-progress").header("Authorization",f.bearer())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.inquiry.billingCandidate").value(false)).andExpect(jsonPath("$.data.billingHold").value(true))
            .andExpect(jsonPath("$.data.completionEligible").value(false));
    }
    @Test void suspendedRecipientIsNotShownAsABillableCandidateInEitherView()throws Exception {
        var f=fixture();var v=completed(f);
        jdbc.update("UPDATE bm_inquiry SET validity_status='VALID',qualification_policy_version='synthetic-q1',reviewed_at=now(),qualified_at=now() WHERE id=?",f.id());
        mvc.perform(get(APP+f.id()).header("Authorization",f.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.data.billingCandidate").value(true));
        jdbc.update("UPDATE business_account SET status='SUSPENDED' WHERE id=?",f.business());
        mvc.perform(get(APP+f.id()).header("Authorization",f.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.data.billingCandidate").value(false));
        mvc.perform(get(APP+f.id()+"/partner-progress").header("Authorization",f.bearer())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.inquiry.billingCandidate").value(false)).andExpect(jsonPath("$.data.billingHold").value(true))
            .andExpect(jsonPath("$.data.completionEligible").value(false));
    }
    @Test void exactRescheduleReplayStillWorksAfterSeoulMidnight()throws Exception {
        clock.advance(java.time.Duration.ofHours(11).plusMinutes(59).plusSeconds(58));
        var f=fixture();var v=contract(f);
        var a=action(f,version(v),"RESCHEDULE").put("reasonCode","SCHEDULE_CHANGED").put("scheduledDate","2026-10-23");
        var first=admin(f,a);clock.advance(java.time.Duration.ofSeconds(4));var retry=admin(f,a);
        assertThat(version(retry)).isEqualTo(version(first));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=? AND action='RESCHEDULE'",Long.class,f.id())).isEqualTo(1);
        a.put("requestId",UUID.randomUUID().toString()).put("version",version(first));
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies()).content(a.toString())).andExpect(status().isBadRequest());
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"MISSING_VERSION","NULL_VERSION","UNKNOWN_FIELDS"})
    void malformedInitialActionCannotMutate(String kind)throws Exception {
        var f=fixture();var bad=action(f,0,"START_CONSULTING");
        switch(kind) {
            case "MISSING_VERSION" -> bad.remove("version");
            case "NULL_VERSION" -> bad.putNull("version");
            case "UNKNOWN_FIELDS" -> bad.put("actorRole","RECIPIENT").put("phone","synthetic-not-a-contact");
            default -> throw new AssertionError();
        }
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies()).content(bad.toString())).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT row_version FROM bm_inquiry WHERE id=?",Long.class,f.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=?",Long.class,f.id())).isZero();
    }
    @Test void changedUnknownFieldCannotReplayAnAcceptedAction()throws Exception {
        var f=fixture();
        var accepted=action(f,0,"START_CONSULTING");admin(f,accepted);accepted.put("evidenceText","must-not-be-accepted");
        mvc.perform(write(post(ADMIN+f.id()+"/partner-progress/actions"),f.cookies()).content(accepted.toString())).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=?",Long.class,f.id())).isEqualTo(1);
    }
}
