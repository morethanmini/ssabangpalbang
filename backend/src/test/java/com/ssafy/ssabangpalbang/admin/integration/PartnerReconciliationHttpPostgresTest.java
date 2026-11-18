package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.billing.*;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Synthetic source facts; actual migrated DB, admin cookies, CSRF, billing and progress transitions. */
@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","app.billing.enabled=true",
    "app.inquiry.enabled=true","app.inquiry.cleanup-enabled=true","app.inquiry.evidence-retention-days=30",
    "app.inquiry.consent-version=synthetic-v1","app.inquiry.consent-notice=synthetic notice",
    "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "app.inquiry.qualification-enabled=true","app.inquiry.qualification-policy-version=synthetic-q1"})
@Import({BillingService.class,BillingSourceService.class,BillingPolicy.Registration.class,AdminBillingController.class,
    InquiryPolicy.Registration.class,InquiryWorkflowService.class,InquiryCipher.class,CurrentInquiryRecipientAccess.class,
    InquiryMetricRecorder.class,ServiceMetricsService.class,MetricsPolicy.Registration.class,
    PartnerProgressService.class,PartnerProgressAdminController.class,PartnerProgressController.class,
    PartnerReconciliationService.class,AdminPartnerReconciliationController.class})
class PartnerReconciliationHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    record Fixture(AdminCookies cookies,long admin,long business,long profile,String kind,String contract) {
        String billing(){return BUSINESSES+"/"+business+"/billing";}
        String report(String invoice){return billing()+"/invoices/"+invoice+"/partner-reconciliation";}
    }
    Fixture fixture(String kind)throws Exception {
        // Close October before login (advancing afterwards would correctly expire the session).
        clock.advance(Duration.ofDays(10));var c=loginBm();var request=businessRequest();
        String type=kind.equals("MOVING")?"MOVING_PARTNER":"INTERIOR_PARTNER";
        ((ObjectNode)request.get("details")).put("businessType",type);
        long business=data(mvc.perform(write(post(BUSINESSES),c).content(request.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,business,0,"PENDING_REVIEW");businessState(c,business,1,"ACTIVE");
        long profile=jdbc.queryForObject("INSERT INTO partner_profile(business_id,service_type,content,details_revision,status,row_version,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,created_at,updated_at) VALUES (?,?,'{}',1,'DRAFT',0,?,?,?,repeat('a',64),now(),now()) RETURNING id",
            Long.class,business,type,adminId,adminId,UUID.randomUUID());
        jdbc.update("INSERT INTO partner_profile_region(partner_id,region_code) VALUES (?,'11680')",profile);
        var f=new Fixture(c,adminId,business,profile,kind,null);
        return new Fixture(c,adminId,business,profile,kind,contract(f,"v1"));
    }
    String contract(Fixture f,String version)throws Exception {
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true);
        r.putObject("terms").put("kind",f.kind()).put("resourceId",f.profile()).put("reference","synthetic-lead").put("version",version)
            .put("startsOn","2026-10-01").put("endsOn","2026-12-01").put("unitPriceKrw",10000).put("vatBps",1000).put("taxRounding","DOWN")
            .put("scopeReference","synthetic-scope").put("billingCycleReference","synthetic-cycle").put("duplicatePolicyReference","synthetic-duplicate")
            .put("objectionPolicyReference","synthetic-objection").put("adjustmentPolicyReference","synthetic-adjustment")
            .put("qualificationPolicyVersion","synthetic-q1").put("evidenceReference","synthetic-evidence");
        String id=data(mvc.perform(write(post(f.billing()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        var sign=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("evidenceReference","synthetic-sign");
        mvc.perform(write(post(f.billing()+"/contracts/"+id+"/sign"),f.cookies()).content(sign.toString())).andExpect(status().isOk());return id;
    }
    UUID lead(Fixture f,Instant qualified)throws Exception {
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@private.test.invalid","private-"+UUID.randomUUID());
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO bm_inquiry(id,member_id,request_id,recipient_business_id,kind,resource_id,consent_version,consented_at,
            received_at,updated_at,contact_ciphertext,fingerprint,evidence_retention_days,evidence_expires_at,
            contact_status,delivery_status,delivered_at,acceptance_status,accepted_at,validity_status,reviewed_at,qualified_at,qualification_policy_version)
            VALUES (?,?,?,?,?,?,'synthetic-v1',?,?,?,'private-encrypted-contact',repeat('a',64),30,?,
            'REACHABLE','DELIVERED',?,'ACCEPTED',?,'VALID',?,?,'synthetic-q1')
            """,id,member,UUID.randomUUID(),f.business(),f.kind(),f.profile(),Timestamp.from(qualified),Timestamp.from(qualified),Timestamp.from(qualified),
            Timestamp.from(clock.instant().plus(Duration.ofDays(20))),Timestamp.from(qualified),Timestamp.from(qualified),Timestamp.from(qualified),Timestamp.from(qualified));return id;
    }
    UUID lead(Fixture f)throws Exception {return lead(f,Instant.parse("2026-10-20T03:00:00Z"));}
    ObjectNode draft(Fixture f){return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true)
        .put("contractId",f.contract()).put("from","2026-10-01").put("to","2026-11-01");}
    JsonNode create(Fixture f,ObjectNode r)throws Exception {return data(mvc.perform(write(post(f.billing()+"/invoices"),f.cookies()).content(r.toString())).andExpect(status().isCreated()).andReturn());}
    JsonNode invoice(Fixture f)throws Exception {return create(f,draft(f));}
    JsonNode report(Fixture f,String id)throws Exception {return data(mvc.perform(get(f.report(id)).secure(true).cookie(f.cookies().session()))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn());}
    ObjectNode action(long version,String name){return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true)
        .put("version",version).put("action",name).put("evidenceReference","synthetic-action");}
    JsonNode issue(Fixture f,String id)throws Exception {return data(mvc.perform(write(post(f.billing()+"/invoices/"+id+"/actions"),f.cookies())
        .content(action(0,"ISSUE").toString())).andExpect(status().isOk()).andReturn());}
    JsonNode progress(Fixture f,UUID lead,long version,String name,String reason)throws Exception {
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("recipientBusinessId",f.business())
            .put("version",version).put("action",name).put("confirmed",true);
        if(reason!=null)r.put("reasonCode",reason);
        return data(mvc.perform(write(post("/api/v1/admin/bm/inquiries/"+lead+"/partner-progress/actions"),f.cookies())
            .content(r.toString())).andExpect(status().isOk()).andReturn());
    }
    @ParameterizedTest @ValueSource(strings={"MOVING","INTERIOR"})
    void validLeadsDeterminePriceAndCompletedServiceIsNotAnAdditionalFee(String kind)throws Exception {
        var f=fixture(kind);lead(f);UUID completed=lead(f);
        jdbc.update("UPDATE bm_inquiry SET partner_stage='COMPLETED',partner_member_confirmation='CONFIRMED',partner_recipient_confirmation='CONFIRMED',partner_review_status='APPROVED',partner_completed_at=?,partner_evidence_reference=? WHERE id=?",Timestamp.from(clock.instant()),UUID.randomUUID(),completed);
        var i=invoice(f);String id=i.path("id").asText();long operations=count("bm_billing_operation");
        var r=report(f,id);
        assertThat(r.path("mode").asText()).isEqualTo("TEST_ONLY");assertThat(r.path("liveBillingEnabled").asBoolean()).isFalse();
        assertThat(r.path("billingBasis").asText()).isEqualTo("VALID_INQUIRY");assertThat(r.path("serviceCompletionAffectsPrice").asBoolean()).isFalse();
        assertThat(r.path("checks").path("mismatches")).isEmpty();assertThat(r.path("checks").path("expectedOriginal").path("total").asLong()).isEqualTo(22000);
        assertThat(r.path("invoice").path("quantity").asLong()).isEqualTo(2);assertThat(r.path("summary").path("approvedServiceCompleted").asLong()).isEqualTo(1);
        assertThat(r.path("sources")).hasSize(2);assertThat(count("bm_billing_operation")).isEqualTo(operations);
    }
    @Test void purposeEndedLeadIsNotReportedAsVerifiedServiceCompletion()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);jdbc.update("UPDATE bm_inquiry SET lifecycle='COMPLETED',contact_ciphertext=NULL WHERE id=?",source);
        var r=report(f,invoice(f).path("id").asText());
        assertThat(r.path("summary").path("approvedServiceCompleted").asLong()).isZero();
        assertThat(r.path("sources").get(0).path("currentCollectible").asBoolean()).isTrue();
        assertThat(r.path("invoice").path("total").asLong()).isEqualTo(11000);
    }
    @Test void progressHoldAndReleaseKeepOriginalEvidenceAndNeverRebillTheSameLead()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);var i=invoice(f);String id=i.path("id").asText();
        progress(f,source,0,"HOLD","EVIDENCE_PENDING");var held=report(f,id);
        assertThat(held.path("sources").get(0).path("currentCollectible").asBoolean()).isFalse();
        assertThat(held.path("reviewReasons").toString()).contains("SOURCE_CHANGED","SOURCE_REVIEW_REQUIRED");
        mvc.perform(write(post(f.billing()+"/invoices/"+id+"/actions"),f.cookies()).content(action(0,"ISSUE").toString())).andExpect(status().isConflict());
        var release=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("recipientBusinessId",f.business()).put("version",1)
            .put("action","RELEASE_HOLD").put("confirmed",true).put("evidenceReference",UUID.randomUUID().toString());
        mvc.perform(write(post("/api/v1/admin/bm/inquiries/"+source+"/partner-progress/actions"),f.cookies()).content(release.toString())).andExpect(status().isOk());
        assertThat(report(f,id).path("sources").get(0).path("currentCollectible").asBoolean()).isTrue();issue(f,id);
        var duplicate=draft(f).put("contractId",contract(f,"v2"));
        mvc.perform(write(post(f.billing()+"/invoices"),f.cookies()).content(duplicate.toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_source WHERE source_id=?",Long.class,source)).isEqualTo(1);
    }
    @Test void retriesReturnTheSameInvoiceAndNeverReserveSourcesTwice()throws Exception {
        var f=fixture("MOVING");lead(f);var request=draft(f);var first=create(f,request);var again=create(f,request);
        assertThat(again.path("id")).isEqualTo(first.path("id"));assertThat(report(f,first.path("id").asText()).path("invoice").path("total").asLong()).isEqualTo(11000);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_invoice WHERE business_id=?",Long.class,f.business())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_source WHERE invoice_id=?",Long.class,UUID.fromString(first.path("id").asText()))).isEqualTo(1);
    }
    @Test void partialReceiptDisputeReversalAndManualCreditReconcileWithoutRewritingOriginal()throws Exception {
        var f=fixture("INTERIOR");UUID source=lead(f);String id=invoice(f).path("id").asText();issue(f,id);
        var payment=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("version",1)
            .put("amount",5000).put("receivedAt",clock.instant().toString()).put("evidenceReference","synthetic-bank");
        var paid=data(mvc.perform(write(post(f.billing()+"/invoices/"+id+"/payments"),f.cookies()).content(payment.toString())).andExpect(status().isOk()).andReturn());
        jdbc.update("UPDATE bm_inquiry SET partner_stage='CONTRACTED' WHERE id=?",source);progress(f,source,0,"DISPUTE","SERVICE_CANCELLED");
        var report=report(f,id);assertThat(report.path("invoice").path("paid").asLong()).isEqualTo(5000);
        assertThat(report.path("invoice").path("balance").asLong()).isEqualTo(6000);assertThat(report.path("summary").path("currentCollectible").asLong()).isZero();
        payment.put("requestId",UUID.randomUUID().toString()).put("version",2).put("amount",1000);
        mvc.perform(write(post(f.billing()+"/invoices/"+id+"/payments"),f.cookies()).content(payment.toString())).andExpect(status().isConflict());
        payment.put("requestId",UUID.randomUUID().toString()).put("amount",5000).put("reversalOf",paid.path("payments").get(0).path("id").asText());
        mvc.perform(write(post(f.billing()+"/invoices/"+id+"/payments"),f.cookies()).content(payment.toString())).andExpect(status().isOk());
        var credit=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("version",3)
            .put("netDelta",-10000).put("reason","CANCEL").put("evidenceReference","synthetic-credit");
        mvc.perform(write(post(f.billing()+"/invoices/"+id+"/adjustments"),f.cookies()).content(credit.toString())).andExpect(status().isOk());
        var result=report(f,id);assertThat(result.path("invoice").path("originalNet").asLong()).isEqualTo(10000);
        assertThat(result.path("invoice").path("total").asLong()).isZero();assertThat(result.path("invoice").path("paid").asLong()).isZero();
        assertThat(result.path("invoice").path("balance").asLong()).isZero();assertThat(result.path("checks").path("mismatches")).isEmpty();
        assertThat(result.path("history").path("items")).hasSize(5);
    }
    @Test void cancelledOrUnqualifiedFactsAreNotNewBillableUnits()throws Exception {
        var f=fixture("MOVING");UUID valid=lead(f),cancelled=lead(f),pending=lead(f);
        jdbc.update("UPDATE bm_inquiry SET lifecycle='CANCELLED',contact_ciphertext=NULL WHERE id=?",cancelled);
        jdbc.update("UPDATE bm_inquiry SET validity_status='PENDING',qualified_at=NULL,qualification_policy_version=NULL,reviewed_at=NULL WHERE id=?",pending);
        var r=report(f,invoice(f).path("id").asText());assertThat(r.path("invoice").path("quantity").asLong()).isEqualTo(1);
        assertThat(r.path("sources").get(0).path("snapshot").path("id").asText()).isEqualTo(valid.toString());
    }
    @Test void missingCurrentSourcePreservesImmutableSnapshotAndDoesNotLeakPersonalData()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);String id=invoice(f).path("id").asText();jdbc.update("DELETE FROM bm_inquiry WHERE id=?",source);
        var r=report(f,id);assertThat(r.path("summary").path("unavailable").asLong()).isEqualTo(1);
        assertThat(r.path("sources").get(0).path("snapshot").path("id").asText()).isEqualTo(source.toString());
        assertThat(r.path("sources").get(0).path("current").isNull()).isTrue();assertThat(r.path("invoice").path("originalNet").asLong()).isEqualTo(10000);
        assertThat(r.toString()).doesNotContain("private.test.invalid","private-encrypted-contact","contactPhone","memberId","nickname","contact_ciphertext");
    }
    @Test void originalHalfOpenKstAttributionSurvivesLaterSamePolicyRequalification()throws Exception {
        var f=fixture("MOVING");Instant from=Instant.parse("2026-09-30T15:00:00Z"),to=Instant.parse("2026-10-31T15:00:00Z");
        UUID first=lead(f,from);lead(f,to.minusSeconds(1));lead(f,from.minusSeconds(1));lead(f,to);
        String id=invoice(f).path("id").asText();jdbc.update("UPDATE bm_inquiry SET qualified_at=?,row_version=row_version+1 WHERE id=?",Timestamp.from(clock.instant()),first);
        var r=report(f,id);assertThat(r.path("invoice").path("quantity").asLong()).isEqualTo(2);assertThat(r.path("checks").path("mismatches")).isEmpty();
        assertThat(r.path("summary").path("currentCollectible").asLong()).isEqualTo(2);issue(f,id);
    }
    @Test void authScopeRevocationAndCursorAreEnforced()throws Exception {
        var f=fixture("MOVING");lead(f);String id=invoice(f).path("id").asText();when(appTokens.parseAccessToken("synthetic-app")).thenReturn(1L);
        mvc.perform(get(f.report(id)).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(f.report(id)).secure(true).header("Authorization","Bearer synthetic-app")).andExpect(status().isUnauthorized());
        var c=login(newAccount(AdminPermission.COMMUNITY).getLoginId(),PASSWORD);
        mvc.perform(get(f.report(id)).secure(true).cookie(c.session())).andExpect(status().isForbidden());
        mvc.perform(get(f.report(id)+"?after=-1").secure(true).cookie(f.cookies().session())).andExpect(status().isBadRequest());
        mvc.perform(get(BUSINESSES+"/"+(f.business()+999999)+"/billing/invoices/"+id+"/partner-reconciliation").secure(true).cookie(f.cookies().session())).andExpect(status().isNotFound());
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",f.admin());
        mvc.perform(get(f.report(id)).secure(true).cookie(f.cookies().session())).andExpect(status().isForbidden());
    }
    @Test void historyPagesWithoutMutatingOriginalOrOperationLedger()throws Exception {
        var f=fixture("MOVING");lead(f);String id=invoice(f).path("id").asText();
        for(int n=0;n<100;n++)jdbc.update("INSERT INTO bm_billing_operation(business_id,request_id,fingerprint,action,entity_id,actor_admin_id,after_state,evidence_reference,created_at) VALUES (?,?,repeat('a',64),'HOLD',?,?,CAST(? AS jsonb),'synthetic-page',?)",
            f.business(),UUID.randomUUID(),UUID.fromString(id),f.admin(),"{\"testOnly\":true}",Timestamp.from(clock.instant()));
        long operations=count("bm_billing_operation");var first=report(f,id);assertThat(first.path("history").path("items")).hasSize(100);
        long after=first.path("history").path("nextAfter").asLong();assertThat(after).isPositive();
        var last=data(mvc.perform(get(f.report(id)+"?after="+after).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andReturn());
        assertThat(last.path("history").path("items")).hasSize(1);assertThat(last.path("history").path("nextAfter").isNull()).isTrue();
        assertThat(count("bm_billing_operation")).isEqualTo(operations);assertThat(jdbc.queryForObject("SELECT row_version FROM bm_billing_invoice WHERE id=?",Long.class,UUID.fromString(id))).isZero();
    }
    @Test void completionWithoutEvidenceReferenceIsNotVerifiedServiceCompletion()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);
        jdbc.update("UPDATE bm_inquiry SET partner_stage='COMPLETED',partner_member_confirmation='CONFIRMED',partner_recipient_confirmation='CONFIRMED',partner_review_status='APPROVED',partner_completed_at=? WHERE id=?",Timestamp.from(clock.instant()),source);
        var r=report(f,invoice(f).path("id").asText());
        assertThat(r.path("summary").path("approvedServiceCompleted").asLong()).isZero();
        assertThat(r.path("sources").get(0).path("approvedServiceCompleted").asBoolean()).isFalse();
        assertThat(r.path("invoice").path("total").asLong()).isEqualTo(11000);
    }
    @Test void currentPolicyChangeBlocksCollectionWithoutChangingTheReservedSnapshot()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);String id=invoice(f).path("id").asText();
        jdbc.update("UPDATE bm_inquiry SET qualification_policy_version='synthetic-q2' WHERE id=?",source);
        var r=report(f,id);assertThat(r.path("sources").get(0).path("currentCollectible").asBoolean()).isFalse();
        assertThat(r.path("sources").get(0).path("reviewReasons").toString()).contains("QUALIFICATION_POLICY_CHANGED");
        assertThat(r.path("sources").get(0).path("snapshot").path("policyVersion").asText()).isEqualTo("synthetic-q1");
        assertThat(r.path("checks").path("mismatches")).isEmpty();
        mvc.perform(write(post(f.billing()+"/invoices/"+id+"/actions"),f.cookies()).content(action(0,"ISSUE").toString())).andExpect(status().isConflict());
    }
    @Test void mismatchedCurrentResourceCannotExposeItsProgressEvidence()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);String id=invoice(f).path("id").asText();UUID evidence=UUID.randomUUID();
        jdbc.update("UPDATE bm_inquiry SET resource_id=?,partner_evidence_reference=? WHERE id=?",f.profile()+99999,evidence,source);
        var r=report(f,id);assertThat(r.path("sources").get(0).path("current").isNull()).isTrue();
        assertThat(r.path("summary").path("unavailable").asLong()).isEqualTo(1);assertThat(r.toString()).doesNotContain(evidence.toString());
    }
    @Test void zeroLeadInvoiceIsZeroNotAnInferredMinimumCharge()throws Exception {
        var f=fixture("INTERIOR");var r=report(f,invoice(f).path("id").asText());
        assertThat(r.path("invoice").path("quantity").asLong()).isZero();assertThat(r.path("checks").path("expectedOriginal").path("total").asLong()).isZero();
        assertThat(r.path("sources")).isEmpty();assertThat(r.path("checks").path("mismatches")).isEmpty();
    }
    String importedInvoice(Fixture f,UUID source,long resource,String sourcePolicy) {
        UUID id=UUID.randomUUID();
        // Schema-valid legacy/import inconsistency: do not mutate an immutable original.
        jdbc.update("""
            INSERT INTO bm_billing_invoice(id,business_id,contract_id,kind,resource_id,period_from,period_to,quantity,net,tax,
              test_only,state,created_by_admin_id,created_at) VALUES (?,?,?,?,?,'2026-10-01','2026-11-01',1,10000,1000,true,'DRAFT',?,?)
            """,id,f.business(),UUID.fromString(f.contract()),f.kind(),resource,f.admin(),Timestamp.from(clock.instant()));
        jdbc.update("INSERT INTO bm_billing_source(invoice_id,source_id,source_version,qualified_at,policy_version) VALUES (?,?,0,?,?)",
            id,source,Timestamp.from(Instant.parse("2026-10-20T03:00:00Z")),sourcePolicy);return id.toString();
    }
    @Test void importedPolicyMismatchCannotClaimCollectionOrApprovedCompletion()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);
        jdbc.update("UPDATE bm_inquiry SET qualification_policy_version='synthetic-q2',partner_stage='COMPLETED',partner_member_confirmation='CONFIRMED',partner_recipient_confirmation='CONFIRMED',partner_review_status='APPROVED',partner_completed_at=?,partner_evidence_reference=? WHERE id=?",
            Timestamp.from(clock.instant()),UUID.randomUUID(),source);
        String id=importedInvoice(f,source,f.profile(),"synthetic-q2");var r=report(f,id);
        assertThat(r.path("checks").path("mismatches").toString()).contains("SOURCE_POLICY_MISMATCH");
        assertThat(r.path("sources").get(0).path("currentCollectible").asBoolean()).isFalse();
        assertThat(r.path("sources").get(0).path("approvedServiceCompleted").asBoolean()).isFalse();
        assertThat(r.path("summary").path("currentCollectible").asLong()).isZero();
        assertThat(r.path("summary").path("approvedServiceCompleted").asLong()).isZero();
        mvc.perform(write(post(f.billing()+"/invoices/"+id+"/actions"),f.cookies()).content(action(0,"ISSUE").toString())).andExpect(status().isConflict());
    }
    @Test void importedInvoiceResourceMismatchHidesCurrentEvidenceAndExplainsTheMismatch()throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);UUID evidence=UUID.randomUUID();
        jdbc.update("UPDATE bm_inquiry SET partner_evidence_reference=? WHERE id=?",evidence,source);
        String id=importedInvoice(f,source,f.profile()+99999,"synthetic-q1");var r=report(f,id);
        assertThat(r.path("checks").path("mismatches").toString()).contains("INVOICE_CONTRACT_MISMATCH");
        assertThat(r.path("sources").get(0).path("current").isNull()).isTrue();
        assertThat(r.path("summary").path("currentCollectible").asLong()).isZero();assertThat(r.toString()).doesNotContain(evidence.toString());
    }
    @ParameterizedTest @ValueSource(booleans={true,false})
    void importedLedgerMismatchCannotBeIssued(boolean changedPolicy)throws Exception {
        var f=fixture("MOVING");UUID source=lead(f);
        if(changedPolicy)jdbc.update("UPDATE bm_inquiry SET qualification_policy_version='synthetic-q2' WHERE id=?",source);
        String id=importedInvoice(f,source,changedPolicy?f.profile():f.profile()+99999,changedPolicy?"synthetic-q2":"synthetic-q1");
        mvc.perform(write(post(f.billing()+"/invoices/"+id+"/actions"),f.cookies()).content(action(0,"ISSUE").toString())).andExpect(status().isConflict());
    }
}
