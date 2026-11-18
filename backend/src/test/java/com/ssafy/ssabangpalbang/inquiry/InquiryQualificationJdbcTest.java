package com.ssafy.ssabangpalbang.inquiry;

import com.fasterxml.jackson.databind.*;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.metrics.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real SQL/service regression without Docker; PostgreSQL constraints are tested separately. */
class InquiryQualificationJdbcTest {
    JdbcTemplate jdbc;TransactionTemplate tx;InquiryWorkflowService service;UUID id;
    final Instant now=Instant.parse("2026-11-02T00:00:00Z");
    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa","");
        jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        jdbc.execute("CREATE TABLE member(id BIGINT PRIMARY KEY,status VARCHAR DEFAULT 'ACTIVE',deleted_at TIMESTAMP WITH TIME ZONE)");
        jdbc.execute("CREATE TABLE business_account(id BIGINT PRIMARY KEY,business_name VARCHAR DEFAULT 'synthetic partner',status VARCHAR DEFAULT 'ACTIVE',deleted_at TIMESTAMP WITH TIME ZONE)");
        jdbc.execute("""
            CREATE TABLE bm_inquiry(id UUID PRIMARY KEY,member_id BIGINT,recipient_business_id BIGINT,
             kind VARCHAR,resource_id BIGINT,lifecycle VARCHAR DEFAULT 'ACTIVE',contact_status VARCHAR DEFAULT 'REACHABLE',
             delivery_status VARCHAR DEFAULT 'DELIVERED',received_at TIMESTAMP WITH TIME ZONE,delivered_at TIMESTAMP WITH TIME ZONE,
             row_version BIGINT DEFAULT 0,deletion_follow_up VARCHAR DEFAULT 'NONE',fingerprint VARCHAR,contact_ciphertext VARCHAR,
             updated_at TIMESTAMP WITH TIME ZONE,acceptance_status VARCHAR DEFAULT 'PENDING',accepted_at TIMESTAMP WITH TIME ZONE,
             rejected_at TIMESTAMP WITH TIME ZONE,validity_status VARCHAR DEFAULT 'PENDING',validity_reason VARCHAR,
             qualification_policy_version VARCHAR,reviewed_at TIMESTAMP WITH TIME ZONE,qualified_at TIMESTAMP WITH TIME ZONE,
             partner_review_status VARCHAR DEFAULT 'PENDING',partner_member_confirmation VARCHAR DEFAULT 'PENDING',
             partner_recipient_confirmation VARCHAR DEFAULT 'PENDING')
            """);
        jdbc.execute("CREATE TABLE bm_inquiry_action(inquiry_id UUID,request_id UUID,actor_member_id BIGINT,actor_admin_id BIGINT,action VARCHAR,fingerprint VARCHAR,created_at TIMESTAMP WITH TIME ZONE,reason_code VARCHAR,policy_version VARCHAR,duplicate_checked BOOLEAN,exclusions_checked BOOLEAN,UNIQUE(inquiry_id,request_id))");
        jdbc.update("INSERT INTO member(id) VALUES (1)");jdbc.update("INSERT INTO business_account(id) VALUES (2)");
        id=UUID.randomUUID();jdbc.update("INSERT INTO bm_inquiry(id,member_id,recipient_business_id,kind,resource_id,received_at,delivered_at) VALUES (?,1,2,'MOVING',3,?,?)",id,java.sql.Timestamp.from(now),java.sql.Timestamp.from(now));
        var values=Map.<String,Object>of("enabled",true,"cleanup-enabled",true,"evidence-retention-days",30,
            "consent-version","synthetic-v1","consent-notice","synthetic notice","encryption-key",Base64.getEncoder().encodeToString(new byte[32]),
            "qualification-enabled",true,"qualification-policy-version","synthetic-q1");
        var p=new Binder(new MapConfigurationPropertySource(values)).bind("",Bindable.of(InquiryPolicy.class)).get();
        var access=mock(AdminBmAccessService.class);when(access.requireActiveBmAdmin()).thenReturn(7L);
        var metrics=new ServiceMetricsService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(false,0,null,false));
        service=new InquiryWorkflowService(jdbc,Clock.fixed(now,ZoneOffset.UTC),p,new InquiryCipher(p),(k,r,b,district)->{},access,new InquiryMetricRecorder(jdbc,metrics));
    }
    InquiryAction action(long version,String action,String reason) {
        var mapper=new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,false);
        var n=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("version",version).put("action",action)
            .put("recipientBusinessId",2).put("confirmed",true).put("policyVersion",action.equals("REVIEW_VALID")?"synthetic-q1":null)
            .put("reasonCode",reason).put("duplicateChecked",action.equals("REVIEW_VALID")).put("exclusionsChecked",action.equals("REVIEW_VALID"));
        return mapper.convertValue(n,InquiryAction.class);
    }
    InquiryView run(InquiryAction a){return tx.execute(s->service.adminAction(id,a));}
    @Test void acceptedDeliveredInquiryBecomesCandidateOnlyAfterExplicitValidReview() {
        assertThat(run(action(0,"RECIPIENT_ACCEPT",null)).billingCandidate()).isFalse();
        assertThat(run(action(1,"REVIEW_VALID",null)).billingCandidate()).isTrue();
        assertThat(run(action(2,"DISPUTE",null)).billingCandidate()).isFalse();
        assertThat(jdbc.queryForObject("SELECT validity_status FROM bm_inquiry WHERE id=?",String.class,id)).isEqualTo("DISPUTED");
    }
    @Test void rejectIsRecordedWithoutPretendingAcceptance() {
        run(action(0,"RECIPIENT_REJECT",null));
        assertThat(jdbc.queryForObject("SELECT acceptance_status FROM bm_inquiry WHERE id=?",String.class,id)).isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("SELECT validity_reason FROM bm_inquiry WHERE id=?",String.class,id)).isEqualTo("RECIPIENT_REJECTED");
        assertThatThrownBy(()->run(action(1,"REVIEW_VALID",null))).isInstanceOf(BusinessException.class);
    }
    @Test void retryDoesNotDuplicateHistoryAndEndedMemberCannotBecomeCandidate() {
        var accept=action(0,"RECIPIENT_ACCEPT",null);run(accept);run(accept);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action",Long.class)).isEqualTo(1);
        run(action(1,"REVIEW_VALID",null));jdbc.update("UPDATE member SET status='WITHDRAWN' WHERE id=1");
        assertThat(tx.execute(s->service.adminGet(id)).billingCandidate()).isFalse();
    }
    @Test void presaleAndBrokerMonthlyAdsAreNeverPerInquiryBillingCandidates() {
        run(action(0,"RECIPIENT_ACCEPT",null));
        jdbc.update("UPDATE bm_inquiry SET kind='PRESALE' WHERE id=?",id);
        assertThat(run(action(1,"REVIEW_VALID",null)).billingCandidate()).isFalse();
        jdbc.update("UPDATE bm_inquiry SET kind='BROKER_LISTING' WHERE id=?",id);
        assertThat(tx.execute(s->service.adminGet(id)).billingCandidate()).isFalse();
    }
}
