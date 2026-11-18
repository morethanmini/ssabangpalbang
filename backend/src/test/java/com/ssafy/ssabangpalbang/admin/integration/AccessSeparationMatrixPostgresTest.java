package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.chat.port.StudyMembershipPort;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.moderation.controller.*;
import com.ssafy.ssabangpalbang.moderation.repository.*;
import com.ssafy.ssabangpalbang.moderation.service.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** BE-029: production filters/controllers/services, real migrated DB; only Redis/JWT transport and
 * unrelated study-membership/notification I/O are replaced. No test authorization controller. */
@Tag("postgres")
@Testcontainers
@SpringBootTest(classes = BmAdminIntegrationTestSupport.TestApplication.class, properties = {
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "ssabangpalbang.advertising.presale.delivery-enabled=true",
        "app.inquiry.enabled=true", "app.inquiry.cleanup-enabled=true",
        "app.inquiry.evidence-retention-days=30", "app.inquiry.consent-version=synthetic-v1",
        "app.inquiry.consent-notice=synthetic approved notice",
        "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@Import({InquiryWorkflowService.class, InquiryMetricRecorder.class, InquiryCipher.class,
        CurrentInquiryRecipientAccess.class, InquiryWorkflowController.class,
        AdminInquiryWorkflowController.class, InquiryPolicy.Registration.class,
        ServiceMetricsService.class, MetricsPolicy.Registration.class,
        MemberSanctionService.class, MemberSanctionRepository.class, ModerationDecisionRepository.class,
        MemberSanctionController.class, UgcRulesAgreementService.class, UgcRulesAgreementRepository.class,
        UgcRulesAgreementController.class, ContentReportController.class, ContentReportService.class,
        ContentReportRepository.class, ContentReportTargetReader.class, ContentReportRateLimiter.class})
class AccessSeparationMatrixPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG = Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", PG::getJdbcUrl);
        p.add("spring.datasource.username", PG::getUsername);
        p.add("spring.datasource.password", PG::getPassword);
        p.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }
    @MockitoBean ModerationNotifier notifications;
    @MockitoBean StudyMembershipPort studyMembership;
    @Autowired UgcRulesAgreementService ugc;
    static final String APP = "/api/v1/advertising/inquiries";
    static final String ADMIN = "/api/v1/admin/bm/inquiries";
    static final String SANCTIONS = "/api/v1/members/me/sanctions";

    @BeforeEach void date() { clock.advance(Duration.ofDays(10)); }

    record Fixture(AdminCookies cookies, long business, long campaign, long member, String token) {
        String bearer() { return "Bearer " + token; }
        String terms() { return APP + "/presale/" + campaign + "/terms"; }
    }

    Fixture fixture() throws Exception {
        var cookies = loginBm();
        // Deliberately collide independent namespaces; a number is not an authority.
        long member = adminId;
        jdbc.update("INSERT INTO member(id,email,nickname) VALUES (?,?,?)", member,
                UUID.randomUUID() + "@test.invalid", UUID.randomUUID().toString());
        String token = UUID.randomUUID().toString();
        when(appTokens.parseAccessToken(token)).thenReturn(member);
        var businessRequest = businessRequest();
        ((ObjectNode) businessRequest.path("details")).put("businessType", "DEVELOPER_ADVERTISER");
        long business = data(mvc.perform(write(post(BUSINESSES), cookies).content(businessRequest.toString()))
                .andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(cookies, business, 0, "PENDING_REVIEW");
        businessState(cookies, business, 1, "ACTIVE");
        var campaignRequest = mapper.createObjectNode().put("clientRequestId", UUID.randomUUID().toString())
                .put("businessId", business);
        ObjectNode details = mapper.valueToTree(completeCampaign());
        details.put("startsAt", clock.instant().minusSeconds(60).toString());
        details.put("endsAt", clock.instant().plusSeconds(600).toString());
        campaignRequest.set("details", details);
        long campaign = data(mvc.perform(write(post(CAMPAIGNS), cookies).content(campaignRequest.toString()))
                .andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        mvc.perform(write(patch(CAMPAIGNS + "/" + campaign + "/status"), cookies)
                .content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"synthetic\"}"))
                .andExpect(status().isOk());
        mvc.perform(write(post(CAMPAIGNS + "/" + campaign + "/reviews"), cookies)
                .content("{\"version\":1,\"revision\":1,\"decision\":\"APPROVE\",\"reason\":\"synthetic\","
                        + "\"checks\":{\"contract\":true,\"rights\":true,\"source\":true,\"claims\":true},"
                        + "\"evidenceReferences\":[\"synthetic\"]}"))
                .andExpect(status().isOk());
        return new Fixture(cookies, business, campaign, member, token);
    }

    void restrict(Fixture f) {
        jdbc.update("""
                INSERT INTO member_sanction(member_id,sanction_type,reason_code,public_reason,internal_memo,
                    starts_at,ends_at,admin_account_id,admin_login_id,policy_version)
                VALUES (?,'COMMUNICATION_RESTRICTION','SPAM','synthetic public reason','private-admin-memo',
                    ?,?,?,'synthetic-operator','PM-009 v1')
                """, f.member(), Timestamp.from(clock.instant()),
                Timestamp.from(clock.instant().plus(Duration.ofDays(7))), adminId);
        ugc.agree(f.member(), UgcRulesAgreementService.CURRENT_VERSION);
    }

    ObjectNode submission(Fixture f) {
        return mapper.createObjectNode().put("requestId", UUID.randomUUID().toString()).put("kind", "PRESALE")
                .put("resourceId", f.campaign()).put("recipientBusinessId", f.business())
                .put("consentVersion", "synthetic-v1").put("agreed", true).put("contactConfirmed", true)
                .put("displayName", "synthetic").put("phone", "01000000000");
    }

    JsonNode createInquiry(Fixture f) throws Exception {
        return data(mvc.perform(post(APP).header("Authorization", f.bearer()).contentType("application/json")
                .content(submission(f).toString())).andExpect(status().isOk()).andReturn());
    }

    ObjectNode action(long version, String action, long business) {
        return mapper.createObjectNode().put("requestId", UUID.randomUUID().toString()).put("version", version)
                .put("action", action).put("recipientBusinessId", business).put("confirmed", true);
    }

    @Test void collidingIdsAndMixedCredentialsNeverPromoteAppOrAdminAuthority() throws Exception {
        var f = fixture();
        mvc.perform(get(BUSINESSES).secure(true).cookie(f.cookies().session())).andExpect(status().isOk());
        mvc.perform(get(BUSINESSES).header("Authorization", f.bearer()).header("X-Admin-Id", adminId))
                .andExpect(status().isUnauthorized());
        mvc.perform(write(post(BUSINESSES), f.cookies())
                .header("Authorization", f.bearer()).content(businessRequest().toString()))
                .andExpect(status().isCreated());
        mvc.perform(get(SANCTIONS).secure(true).cookie(f.cookies().session())).andExpect(status().isUnauthorized());
        mvc.perform(get(SANCTIONS).secure(true).cookie(f.cookies().session()).header("Authorization", f.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post(ADMIN + "/" + UUID.randomUUID() + "/actions").secure(true)
                .cookie(f.cookies().csrf()).header("X-XSRF-TOKEN", f.cookies().csrf().getValue())
                .header("Authorization", f.bearer()).contentType("application/json")
                .content(action(0, "DELIVER", f.business()).toString())).andExpect(status().isUnauthorized());
    }

    @Test void communicationRestrictionPreservesAdminOperationsReportsAndPrivateInquiry() throws Exception {
        var f = fixture(); restrict(f);
        assertThatThrownBy(() -> ugc.requireWritable(f.member())).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMUNICATION_RESTRICTED));
        mvc.perform(get(BUSINESSES).secure(true).cookie(f.cookies().session())).andExpect(status().isOk());
        mvc.perform(get(SANCTIONS).header("Authorization", f.bearer())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sanctions[0].active").value(true))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-admin-memo"))))
                .andExpect(jsonPath("$.data.sanctions[0].adminLoginId").doesNotExist());
        mvc.perform(post("/api/v1/content-reports").header("Authorization", f.bearer()).contentType("application/json")
                .content(mapper.createObjectNode().put("targetType", "PRESALE_CAMPAIGN").put("targetId", f.campaign())
                        .put("reason", "MISINFORMATION").put("description", "synthetic report").toString()))
                .andExpect(status().isCreated());
        var inquiry = createInquiry(f);
        mvc.perform(post(APP + "/" + inquiry.path("id").asText() + "/end").header("Authorization", f.bearer())
                .contentType("application/json").content(action(0, "WITHDRAW", f.business()).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.lifecycle").value("WITHDRAWN"));
        clock.advance(Duration.ofDays(7));
        assertThatCode(() -> ugc.requireWritable(f.member())).doesNotThrowAnyException();
    }

    @ParameterizedTest @ValueSource(strings = {"REVOKED", "DISABLED"})
    void adminRevocationDoesNotAlterAppSanctionOrEssentialAccess(String change) throws Exception {
        var f = fixture(); restrict(f);
        if (change.equals("REVOKED")) jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=?", adminId);
        else jdbc.update("UPDATE admin_account SET status='DISABLED' WHERE id=?", adminId);
        mvc.perform(get(BUSINESSES).secure(true).cookie(f.cookies().session()))
                .andExpect(change.equals("REVOKED") ? status().isForbidden() : status().isUnauthorized());
        mvc.perform(get(SANCTIONS).header("Authorization", f.bearer())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sanctions[0].active").value(true));
        createInquiry(f);
        assertThatThrownBy(() -> ugc.requireWritable(f.member())).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMUNICATION_RESTRICTED));
    }

    @ParameterizedTest @ValueSource(strings = {"SUSPENDED", "EXPIRED", "DELETED"})
    void businessStopBlocksNewWorkButPreservesOwnedHistoryAndWithdrawal(String state) throws Exception {
        var f = fixture(); var inquiry = createInquiry(f); restrict(f);
        String id = inquiry.path("id").asText();
        if (state.equals("DELETED")) {
            mvc.perform(write(delete(BUSINESSES + "/" + f.business()), f.cookies())
                    .content("{\"version\":2,\"reason\":\"synthetic\"}")).andExpect(status().isOk());
        } else businessState(f.cookies(), f.business(), 2, state);
        mvc.perform(get(f.terms()).header("Authorization", f.bearer())).andExpect(status().isConflict());
        mvc.perform(post(APP).header("Authorization", f.bearer()).contentType("application/json")
                .content(submission(f).toString())).andExpect(status().isConflict());
        mvc.perform(write(post(ADMIN + "/" + id + "/actions"), f.cookies())
                .content(action(0, "CONTACT_REACHABLE", f.business()).toString())).andExpect(status().isConflict());
        mvc.perform(get(APP + "/" + id).header("Authorization", f.bearer())).andExpect(status().isOk());
        mvc.perform(get(ADMIN + "/" + id).secure(true).cookie(f.cookies().session()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post(APP + "/" + id + "/end").header("Authorization", f.bearer()).contentType("application/json")
                .content(action(0, "WITHDRAW", f.business()).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.lifecycle").value("WITHDRAWN"));
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?", String.class, UUID.fromString(id))).isNull();
    }

    @Test void deliveredInquiryDeletionFollowUpRemainsAvailableAfterBusinessAndCommunicationStop() throws Exception {
        var f = fixture(); String id = createInquiry(f).path("id").asText();
        mvc.perform(write(post(ADMIN + "/" + id + "/actions"), f.cookies())
                .content(action(0, "CONTACT_REACHABLE", f.business()).toString())).andExpect(status().isOk());
        mvc.perform(write(post(ADMIN + "/" + id + "/actions"), f.cookies())
                .content(action(1, "DELIVER", f.business()).toString())).andExpect(status().isOk());
        businessState(f.cookies(), f.business(), 2, "SUSPENDED"); restrict(f);
        mvc.perform(post(APP + "/" + id + "/end").header("Authorization", f.bearer()).contentType("application/json")
                .content(action(2, "WITHDRAW", f.business()).toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletionFollowUp").value("REQUIRED"));
        mvc.perform(write(post(ADMIN + "/" + id + "/actions"), f.cookies())
                .content(action(3, "DELETION_REQUESTED", f.business()).toString())).andExpect(status().isOk());
        mvc.perform(write(post(ADMIN + "/" + id + "/actions"), f.cookies())
                .content(action(4, "DELETION_CONFIRMED", f.business()).toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletionFollowUp").value("CONFIRMED"));
    }

    @Test void foreignMemberOrRecipientIdsCannotGrantOwnershipOrBusinessPortalAccess() throws Exception {
        var owner = fixture(); var other = fixture();
        String id = createInquiry(owner).path("id").asText();
        mvc.perform(get(APP + "/" + id + "?memberId=" + owner.member() + "&businessId=" + owner.business())
                .header("Authorization", other.bearer())).andExpect(status().isNotFound());
        mvc.perform(post(APP + "/" + id + "/end").header("Authorization", other.bearer()).contentType("application/json")
                .content(action(0, "WITHDRAW", owner.business()).toString())).andExpect(status().isNotFound());
        var forged = submission(owner).put("recipientBusinessId", other.business());
        mvc.perform(post(APP).header("Authorization", owner.bearer()).contentType("application/json")
                .content(forged.toString())).andExpect(status().isConflict());
        mvc.perform(get(ADMIN + "/" + id + "?businessId=" + owner.business()).header("Authorization", other.bearer())
                .header("X-Admin-Id", owner.member())).andExpect(status().isUnauthorized());
        var community = newAccount(AdminPermission.COMMUNITY);
        var cookies = login(community.getLoginId(), PASSWORD);
        mvc.perform(get(ADMIN + "/" + id).secure(true).cookie(cookies.session())).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT lifecycle FROM bm_inquiry WHERE id=?", String.class, UUID.fromString(id))).isEqualTo("ACTIVE");
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void eitherDirectionOfPersonalBlockPreservesReportsButNotForeignOwnership(boolean reversed) throws Exception {
        var reporter = fixture(); var author = fixture(); restrict(reporter);
        jdbc.update("INSERT INTO member_block(blocker_id,blocked_id) VALUES (?,?)",
                reversed ? author.member() : reporter.member(), reversed ? reporter.member() : author.member());
        long post = jdbc.queryForObject("""
                INSERT INTO post(board_type,author_id,title,content)
                VALUES ('FREE',?,'synthetic title','synthetic content') RETURNING id
                """, Long.class, author.member());
        long report = data(mvc.perform(post("/api/v1/content-reports").header("Authorization", reporter.bearer())
                .contentType("application/json").content(mapper.createObjectNode().put("targetType", "POST")
                        .put("targetId", post).put("reason", "SPAM").toString()))
                .andExpect(status().isCreated()).andReturn()).path("reportId").asLong();
        assertThat(report).isPositive();
        mvc.perform(get("/api/v1/content-reports/" + report).header("Authorization", reporter.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reportId").value(report));
        mvc.perform(get("/api/v1/content-reports/" + report + "?reporterId=" + reporter.member())
                .header("Authorization", author.bearer())).andExpect(status().isNotFound());
        mvc.perform(get(BUSINESSES).secure(true).cookie(reporter.cookies().session())).andExpect(status().isOk());
        createInquiry(reporter);
    }
}
