package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.billing.*;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","app.billing.enabled=true"})
@Import({BillingService.class,BillingSourceService.class,BillingPolicy.Registration.class,InquiryPolicy.Registration.class,AdminBillingController.class,
    BrokerReconciliationService.class,AdminBrokerReconciliationController.class})
class BrokerReconciliationHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    record Fixture(AdminCookies cookies,long admin,long business,long office,String contract,String invoice) {
        String billing(){return BUSINESSES+"/"+business+"/billing";}
        String report(){return billing()+"/invoices/"+invoice+"/broker-reconciliation";}
    }
    Fixture fixture()throws Exception {
        var cookies=loginBm();long actor=adminId;var b=businessRequest();((ObjectNode)b.get("details")).put("businessType","REAL_ESTATE_BROKER");
        long business=data(mvc.perform(write(post(BUSINESSES),cookies).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(cookies,business,0,"PENDING_REVIEW");businessState(cookies,business,1,"ACTIVE");
        var review=mapper.createObjectNode().put("version",1).put("businessVersion",2).put("decision","CONFIRM")
            .put("method","synthetic").put("checkedAt","2026-10-01T00:00:00Z").put("validUntil","2026-12-01T00:00:00Z").put("reason","synthetic");
        review.putArray("evidenceReferences").add("synthetic");review.putObject("checks").put("registration",true).put("officeIdentity",true).put("representative",true).put("operatingStatus",true);
        long office=jdbc.queryForObject("INSERT INTO broker_office(business_id,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,details,details_revision,status,verification,confirmed_business_version,row_version,created_at,updated_at) VALUES (?,?,?,?,repeat('a',64),'{\"serviceRegionCodes\":[\"11680\"],\"contactPhone\":\"01099998888\"}',1,'VERIFIED',CAST(? AS jsonb),2,0,now(),now()) RETURNING id",
            Long.class,business,actor,actor,UUID.randomUUID(),review.toString());
        String base=BUSINESSES+"/"+business+"/billing";
        var request=contractRequest(office,"v1");
        String contract=data(mvc.perform(write(post(base+"/contracts"),cookies).content(request.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        var sign=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("evidenceReference","synthetic-sign");
        mvc.perform(write(post(base+"/contracts/"+contract+"/sign"),cookies).content(sign.toString())).andExpect(status().isOk());
        var draft=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("contractId",contract).put("from","2026-10-01").put("to","2026-11-01");
        String invoice=data(mvc.perform(write(post(base+"/invoices"),cookies).content(draft.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        return new Fixture(cookies,actor,business,office,contract,invoice);
    }
    ObjectNode contractRequest(long office,String version) {
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true);
        r.putObject("terms").put("kind","BROKER").put("resourceId",office).put("reference","synthetic-monthly").put("version",version)
            .put("startsOn","2026-10-01").put("endsOn","2026-11-01").put("unitPriceKrw",200000).put("vatBps",1000).put("taxRounding","DOWN")
            .put("scopeReference","synthetic-scope").put("billingCycleReference","synthetic-cycle").put("duplicatePolicyReference","synthetic-duplicate")
            .put("objectionPolicyReference","synthetic-objection").put("adjustmentPolicyReference","synthetic-adjustment").put("evidenceReference","synthetic-evidence");return r;
    }
    org.springframework.test.web.servlet.ResultActions report(Fixture f)throws Exception {
        return mvc.perform(get(f.report()).secure(true).cookie(f.cookies().session()));
    }
    @Test void monthlyReportUsesOneOfficeUnitAndNeverChargesForInquiryOrListingCounts()throws Exception {
        var f=fixture();long operations=count("bm_billing_operation");
        report(f).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.mode").value("TEST_ONLY")).andExpect(jsonPath("$.data.liveBillingEnabled").value(false))
            .andExpect(jsonPath("$.data.billingBasis").value("MONTHLY_EXPOSURE"))
            .andExpect(jsonPath("$.data.inquiriesAffectPrice").value(false)).andExpect(jsonPath("$.data.checks.mismatches").isEmpty())
            .andExpect(jsonPath("$.data.checks.expectedOriginal.total").value(220000))
            .andExpect(jsonPath("$.data.invoice.quantity").value(1)).andExpect(jsonPath("$.data.invoice.sources").isEmpty())
            .andExpect(jsonPath("$.data.office.collectible").value(true)).andExpect(jsonPath("$.data.invoice.total").value(220000))
            .andExpect(jsonPath("$.data.inquiries.retentionLimited").value(true));
        assertThat(count("bm_billing_operation")).isEqualTo(operations);
    }
    long listing(Fixture f,String status,boolean deleted) {
        long apartment=jdbc.queryForObject("INSERT INTO apartment(complex_code,name,address,district_code,longitude,latitude,created_at,updated_at) VALUES (?,'synthetic','서울 가상로','11680',127,37.5,now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        return jdbc.queryForObject("INSERT INTO property_listing(office_id,source_reference,apartment_id,content,details_revision,status,approval,row_version,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,created_at,updated_at,deleted_at,deleted_by_admin_id) VALUES (?,?,?,'{}',1,?,CAST(? AS jsonb),0,?,?,?,repeat('a',64),now(),now(),?,?) RETURNING id",Long.class,
            f.office(),UUID.randomUUID().toString(),apartment,status,"ACTIVE".equals(status)?"{}":null,f.admin(),f.admin(),UUID.randomUUID(),deleted?Timestamp.from(clock.instant()):null,deleted?f.admin():null);
    }
    void inquiry(Fixture f,long listing,Instant at,String validity,String lifecycle,Instant expiry) {
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@private.test.invalid","private-"+UUID.randomUUID());
        boolean valid="VALID".equals(validity);boolean reviewed=!"PENDING".equals(validity);
        String reason=switch(validity){case "INVALID"->"DUPLICATE";case "DISPUTED"->"DISPUTED";default->null;};
        jdbc.update("""
            INSERT INTO bm_inquiry(id,member_id,request_id,recipient_business_id,kind,resource_id,consent_version,consented_at,received_at,updated_at,
              lifecycle,contact_status,delivery_status,delivered_at,contact_ciphertext,fingerprint,evidence_retention_days,evidence_expires_at,
              acceptance_status,accepted_at,validity_status,validity_reason,reviewed_at,qualified_at,qualification_policy_version)
            VALUES (?,?,?,?,'BROKER_LISTING',?,'synthetic-consent',?,?,?, ?,?,?,?, ?,repeat('a',64),30,?, ?,?,?,?,?,?,?)
            """,UUID.randomUUID(),member,UUID.randomUUID(),f.business(),listing,Timestamp.from(at),Timestamp.from(at),Timestamp.from(at),
            lifecycle,valid?"REACHABLE":"UNVERIFIED",valid?"DELIVERED":"NOT_DELIVERED",valid?Timestamp.from(at):null,
            "ACTIVE".equals(lifecycle)?"private-synthetic-ciphertext":null,expiry==null?null:Timestamp.from(expiry),
            valid?"ACCEPTED":"PENDING",valid?Timestamp.from(at):null,validity,reason,reviewed?Timestamp.from(at):null,valid?Timestamp.from(at):null,valid?"synthetic-policy":null);
    }
    @Test void inquiryCountsAreRetainedHalfOpenKstFactsScopedToThisOfficeNotBillableUnits()throws Exception {
        // Close the synthetic month before login; advancing after login correctly expires sessions.
        clock.advance(java.time.Duration.ofDays(10));var f=fixture();var other=fixture();
        long active=listing(f,"ACTIVE",false),paused=listing(f,"SUSPENDED",false),deleted=listing(f,"DRAFT",true);
        long foreign=listing(other,"ACTIVE",false);Instant start=Instant.parse("2026-09-30T15:00:00Z"),end=Instant.parse("2026-10-31T15:00:00Z");
        inquiry(f,active,start,"VALID","ACTIVE",null);
        inquiry(f,paused,start.plusSeconds(1),"INVALID","ACTIVE",null);
        inquiry(f,deleted,start.plusSeconds(2),"DISPUTED","ACTIVE",null);
        inquiry(f,active,end.minusSeconds(1),"PENDING","WITHDRAWN",null);
        inquiry(f,active,start.minusSeconds(1),"PENDING","ACTIVE",null);
        inquiry(f,active,end,"PENDING","ACTIVE",null);
        inquiry(f,active,start.plusSeconds(3),"PENDING","ACTIVE",clock.instant());
        inquiry(other,foreign,start,"VALID","ACTIVE",null);
        // Even a malformed recipient/office pairing must not leak into this business's report.
        inquiry(f,foreign,start,"VALID","ACTIVE",null);
        var result=report(f).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.inquiries.received").value(4)).andExpect(jsonPath("$.data.inquiries.valid").value(1))
            .andExpect(jsonPath("$.data.inquiries.invalid").value(1)).andExpect(jsonPath("$.data.inquiries.disputed").value(1))
            .andExpect(jsonPath("$.data.inquiries.withdrawn").value(1)).andExpect(jsonPath("$.data.listings.totalRetained").value(3))
            .andExpect(jsonPath("$.data.listings.activeStatus").value(1)).andExpect(jsonPath("$.data.listings.suspended").value(1))
            .andExpect(jsonPath("$.data.listings.deleted").value(1)).andExpect(jsonPath("$.data.invoice.quantity").value(1))
            .andExpect(jsonPath("$.data.invoice.total").value(220000)).andExpect(jsonPath("$.data.invoice.sources").isEmpty())
            .andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItems("INQUIRY_REVIEW_REQUIRED","LISTING_STATE_REVIEW_REQUIRED"))).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("01099998888","private-","private.test.invalid","contactPhone","memberId","contact_ciphertext");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_source WHERE invoice_id=?",Long.class,UUID.fromString(f.invoice()))).isZero();
    }
    @Test void futureReceivedFactsAreNotIncludedInTheAsOfSnapshot()throws Exception {
        var f=fixture();long listing=listing(f,"DRAFT",false);
        inquiry(f,listing,clock.instant().plusSeconds(1),"PENDING","ACTIVE",null);
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.inquiries.received").value(0))
            .andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItem("PERIOD_STILL_OPEN")));
    }
    @Test void pausedOfficeDoesNotAutoRefundAndManualCreditPreservesOriginalAndHistory()throws Exception {
        var f=fixture();jdbc.update("UPDATE broker_office SET status='SUSPENDED' WHERE id=?",f.office());
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.invoice.originalNet").value(200000))
            .andExpect(jsonPath("$.data.invoice.total").value(220000)).andExpect(jsonPath("$.data.office.collectible").value(false))
            .andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItems("OFFICE_NOT_VERIFIED","SOURCE_CHANGED","MANUAL_ADJUSTMENT_REVIEW_REQUIRED")));
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("version",0)
            .put("netDelta",-20000).put("reason","OUTAGE").put("evidenceReference","synthetic-outage");
        mvc.perform(write(post(f.billing()+"/invoices/"+f.invoice()+"/adjustments"),f.cookies()).content(r.toString())).andExpect(status().isOk());
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.checks.mismatches").isEmpty())
            .andExpect(jsonPath("$.data.checks.expectedOriginal.total").value(220000)).andExpect(jsonPath("$.data.invoice.total").value(198000))
            .andExpect(jsonPath("$.data.history.items[1].before.total").value(220000)).andExpect(jsonPath("$.data.history.items[1].after.total").value(198000));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_adjustment WHERE invoice_id=?",Long.class,UUID.fromString(f.invoice()))).isEqualTo(1);
    }
    @Test void historyIsPagedAndRepeatedReadsCannotMutateLedger()throws Exception {
        var f=fixture();
        for(int n=0;n<100;n++)jdbc.update("INSERT INTO bm_billing_operation(business_id,request_id,fingerprint,action,entity_id,actor_admin_id,after_state,evidence_reference,created_at) VALUES (?,?,repeat('a',64),'HOLD',?,?,CAST(? AS jsonb),'synthetic-page',?)",
            f.business(),UUID.randomUUID(),UUID.fromString(f.invoice()),f.admin(),"{\"testOnly\":true}",Timestamp.from(clock.instant()));
        long operations=count("bm_billing_operation");
        var first=data(report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.history.items.length()").value(100)).andReturn());
        long cursor=first.path("history").path("nextAfter").asLong();assertThat(cursor).isPositive();
        mvc.perform(get(f.report()+"?after="+cursor).secure(true).cookie(f.cookies().session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.history.items.length()").value(1)).andExpect(jsonPath("$.data.history.nextAfter").isEmpty());
        report(f).andExpect(status().isOk());assertThat(count("bm_billing_operation")).isEqualTo(operations);
        assertThat(jdbc.queryForObject("SELECT row_version FROM bm_billing_invoice WHERE id=?",Long.class,UUID.fromString(f.invoice()))).isZero();
    }
    @Test void actualAdminBmSessionIsRequiredAndRevocationIsImmediate()throws Exception {
        var f=fixture();when(appTokens.parseAccessToken("synthetic-app")).thenReturn(1L);
        mvc.perform(get(f.report()).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(f.report()).secure(true).header("Authorization","Bearer synthetic-app")).andExpect(status().isUnauthorized());
        var other=newAccount(AdminPermission.COMMUNITY);var cookies=login(other.getLoginId(),PASSWORD);
        mvc.perform(get(f.report()).secure(true).cookie(cookies.session())).andExpect(status().isForbidden());
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",f.admin());
        report(f).andExpect(status().isForbidden());
    }
    @Test void crossBusinessNegativeCursorAndDeletedSourceKeepTheirDistinctSemantics()throws Exception {
        var f=fixture();var other=fixture();
        mvc.perform(get(other.billing()+"/invoices/"+f.invoice()+"/broker-reconciliation").secure(true).cookie(other.cookies().session())).andExpect(status().isNotFound());
        mvc.perform(get(f.report()+"?after=-1").secure(true).cookie(f.cookies().session())).andExpect(status().isBadRequest());
        jdbc.update("UPDATE broker_office SET deleted_at=?,deleted_by_admin_id=? WHERE id=?",Timestamp.from(clock.instant()),f.admin(),f.office());
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.office.deleted").value(true))
            .andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItems("OFFICE_DELETED","SOURCE_CHANGED")))
            .andExpect(jsonPath("$.data.invoice.total").value(220000));
    }
    @Test void brokerCannotInvoicePartialMonthsOrDuplicateAcrossContractVersions()throws Exception {
        var f=fixture();
        mvc.perform(get(f.billing()+"/contracts/"+f.contract()+"/estimate?from=2026-10-02&to=2026-11-01").secure(true).cookie(f.cookies().session())).andExpect(status().isBadRequest());
        var r=contractRequest(f.office(),"v2");
        String c=data(mvc.perform(write(post(f.billing()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        var sign=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("evidenceReference","synthetic-sign");
        mvc.perform(write(post(f.billing()+"/contracts/"+c+"/sign"),f.cookies()).content(sign.toString())).andExpect(status().isOk());
        var draft=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("contractId",c).put("from","2026-10-01").put("to","2026-11-01");
        mvc.perform(write(post(f.billing()+"/invoices"),f.cookies()).content(draft.toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_invoice WHERE business_id=?",Long.class,f.business())).isEqualTo(1);
    }
}
