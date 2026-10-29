package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Existing campaign contract through real login, cookie/CSRF, HTTP and persistence. */
@SpringBootTest(classes = BmAdminIntegrationTestSupport.TestApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:bm_campaign_lifecycle;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"})
class BmCampaignLifecycleHttpTest extends BmAdminIntegrationTestSupport {
    @Test
    void approvedPeriodIsStartInclusiveAndEndExclusiveWithoutPublishing() throws Exception {
        var f = createCampaign();
        submit(f, 0);
        approve(f, 1, 1);
        assertReadiness(detail(f), "SCHEDULED", false);

        clock.advance(Duration.ofSeconds(10).minusNanos(1_000));
        assertReadiness(detail(f), "SCHEDULED", false);
        clock.advance(Duration.ofNanos(1_000));
        assertReadiness(detail(f), "READY", true);
        clock.advance(Duration.ofSeconds(10).minusNanos(1_000));
        assertReadiness(detail(f), "READY", true);
        clock.advance(Duration.ofNanos(1_000));
        assertReadiness(detail(f), "EXPIRED", false);

        assertThat(detail(f).path("status").asText()).isEqualTo("APPROVED");
        assertThat(auditCount(f)).isEqualTo(3);
    }

    @Test
    void materialReplacementRevokesApprovalAndPreservesReviewedRevision() throws Exception {
        var f = createCampaign();
        submit(f, 0);
        approve(f, 1, 1);
        String reviewed = jdbc.queryForObject(
                "SELECT details FROM presale_campaign_revision WHERE campaign_id=? AND revision=1",
                String.class, f.id());
        var replacement = f.request().path("details").deepCopy();
        ((ObjectNode) replacement).put("title", "새로 검토할 가상 분양 안내");
        var request = mapper.createObjectNode().put("version", 2).put("reason", "소재 변경");
        request.set("details", replacement);

        var changed = data(mvc.perform(write(put(CAMPAIGNS + "/" + f.id()), f.cookies())
                .content(request.toString())).andExpect(status().isOk()).andReturn());
        assertThat(changed.path("status").asText()).isEqualTo("DRAFT");
        assertThat(changed.path("revision").asInt()).isEqualTo(2);
        assertThat(changed.path("version").asLong()).isEqualTo(3);
        assertThat(changed.path("details").path("title").asText()).isEqualTo("새로 검토할 가상 분양 안내");
        assertReadiness(changed, "DRAFT", false);
        assertThat(jdbc.queryForObject("SELECT approved_revision FROM presale_campaign WHERE id=?",
                Integer.class, f.id())).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT details FROM presale_campaign_revision WHERE campaign_id=? AND revision=1",
                String.class, f.id())).isEqualTo(reviewed);

        var beforeReplay = snapshot(f);
        mvc.perform(write(put(CAMPAIGNS + "/" + f.id()), f.cookies()).content(request.toString()))
                .andExpect(status().isConflict());
        assertThat(snapshot(f)).isEqualTo(beforeReplay);
        assertThat(auditCount(f)).isEqualTo(4);
    }

    @Test
    void suspensionCannotBypassSubmissionAndFreshReview() throws Exception {
        var f = createCampaign();
        submit(f, 0);
        approve(f, 1, 1);
        changeStatus(f, 2, "SUSPENDED");

        var beforeDirectApproval = snapshot(f);
        mvc.perform(write(patch(CAMPAIGNS + "/" + f.id() + "/status"), f.cookies())
                .content(statusBody(3, "APPROVED").toString())).andExpect(status().isConflict());
        assertThat(snapshot(f)).isEqualTo(beforeDirectApproval);
        var beforeReview = snapshot(f);
        mvc.perform(write(post(CAMPAIGNS + "/" + f.id() + "/reviews"), f.cookies())
                .content(reviewBody(3, 1).toString())).andExpect(status().isConflict());
        assertThat(snapshot(f)).isEqualTo(beforeReview);
        assertThat(detail(f).path("status").asText()).isEqualTo("SUSPENDED");
        assertThat(auditCount(f)).isEqualTo(4);

        submit(f, 3);
        approve(f, 4, 1);
        assertThat(detail(f).path("version").asLong()).isEqualTo(5);
        assertReadiness(detail(f), "SCHEDULED", false);
        assertThat(auditCount(f)).isEqualTo(6);
    }

    @Test
    void expirationAtContractEndRejectsReviewWithoutAuditMutation() throws Exception {
        var f = createCampaign();
        submit(f, 0);
        clock.advance(Duration.ofSeconds(20));

        var beforeReview = snapshot(f);
        mvc.perform(write(post(CAMPAIGNS + "/" + f.id() + "/reviews"), f.cookies())
                .content(reviewBody(1, 1).toString())).andExpect(status().isBadRequest());
        assertThat(snapshot(f)).isEqualTo(beforeReview);
        var current = detail(f);
        assertThat(current.path("status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(current.path("version").asLong()).isEqualTo(1);
        assertReadiness(current, "EXPIRED", false);
        assertThat(jdbc.queryForObject("SELECT approved_revision FROM presale_campaign WHERE id=?",
                Integer.class, f.id())).isNull();
        assertThat(auditCount(f)).isEqualTo(2);
    }

    @Test
    void logicalDeletionPreservesHistoryAndRejectsOriginalCreateReplay() throws Exception {
        var f = createCampaign();
        submit(f, 0);
        approve(f, 1, 1);
        mvc.perform(write(delete(CAMPAIGNS + "/" + f.id()), f.cookies())
                .content("{\"version\":2,\"reason\":\"가상 계약 종료\"}"))
                .andExpect(status().isOk());

        mvc.perform(get(CAMPAIGNS + "/" + f.id()).secure(true).cookie(f.cookies().session()))
                .andExpect(status().isNotFound());
        var beforeReplay = snapshot(f);
        mvc.perform(write(post(CAMPAIGNS), f.cookies()).content(f.request().toString()))
                .andExpect(status().isConflict());
        assertThat(snapshot(f)).isEqualTo(beforeReplay);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign WHERE id=? AND deleted_at IS NOT NULL",
                Long.class, f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_revision WHERE campaign_id=?",
                Long.class, f.id())).isEqualTo(1);
        assertThat(auditCount(f)).isEqualTo(4);
    }

    private Fixture createCampaign() throws Exception {
        var cookies = loginBm();
        var business = businessRequest();
        ((ObjectNode) business.path("details")).put("businessType", "DEVELOPER_ADVERTISER");
        long businessId = data(mvc.perform(write(post(BUSINESSES), cookies).content(business.toString()))
                .andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(cookies, businessId, 0, "PENDING_REVIEW");
        businessState(cookies, businessId, 1, "ACTIVE");
        ObjectNode details = mapper.valueToTree(completeCampaign());
        details.put("startsAt", clock.instant().plusSeconds(10).toString());
        details.put("endsAt", clock.instant().plusSeconds(20).toString());
        ((ObjectNode) details.path("contract")).put("endsAt", clock.instant().plusSeconds(20).toString());
        var request = mapper.createObjectNode().put("clientRequestId", UUID.randomUUID().toString())
                .put("businessId", businessId);
        request.set("details", details);
        long id = data(mvc.perform(write(post(CAMPAIGNS), cookies).content(request.toString()))
                .andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        return new Fixture(cookies, id, request);
    }

    private JsonNode detail(Fixture f) throws Exception {
        return data(mvc.perform(get(CAMPAIGNS + "/" + f.id()).secure(true).cookie(f.cookies().session()))
                .andExpect(status().isOk()).andReturn());
    }

    private void submit(Fixture f, long version) throws Exception { changeStatus(f, version, "PENDING_REVIEW"); }

    private void changeStatus(Fixture f, long version, String target) throws Exception {
        mvc.perform(write(patch(CAMPAIGNS + "/" + f.id() + "/status"), f.cookies())
                .content(statusBody(version, target).toString())).andExpect(status().isOk());
    }

    private ObjectNode statusBody(long version, String target) {
        return mapper.createObjectNode().put("version", version).put("status", target).put("reason", "가상 검토");
    }

    private void approve(Fixture f, long version, int revision) throws Exception {
        mvc.perform(write(post(CAMPAIGNS + "/" + f.id() + "/reviews"), f.cookies())
                .content(reviewBody(version, revision).toString())).andExpect(status().isOk());
    }

    private ObjectNode reviewBody(long version, int revision) {
        var body = mapper.createObjectNode().put("version", version).put("revision", revision)
                .put("decision", "APPROVE").put("reason", "가상 근거 확인");
        body.putObject("checks").put("contract", true).put("rights", true).put("source", true).put("claims", true);
        body.putArray("evidenceReferences").add("isolated-test-evidence");
        return body;
    }

    private long auditCount(Fixture f) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_audit WHERE campaign_id=?", Long.class, f.id());
    }

    private CampaignSnapshot snapshot(Fixture f) {
        return new CampaignSnapshot(
                snapshotRows("SELECT * FROM presale_campaign WHERE id=?", f.id()),
                snapshotRows("SELECT * FROM presale_campaign_revision WHERE campaign_id=? ORDER BY revision", f.id()),
                snapshotRows("SELECT * FROM presale_campaign_audit WHERE campaign_id=? ORDER BY id", f.id()));
    }

    private List<Map<String, String>> snapshotRows(String sql, long campaignId) {
        return jdbc.query(sql, (rs, rowNumber) -> {
            Map<String, String> values = new LinkedHashMap<>();
            var columns = rs.getMetaData();
            for (int column = 1; column <= columns.getColumnCount(); column++) {
                values.put(columns.getColumnLabel(column), rs.getString(column));
            }
            return values;
        }, campaignId);
    }

    private static void assertReadiness(JsonNode response, String phase, boolean contentEligible) {
        assertThat(response.path("eligibility").path("phase").asText()).isEqualTo(phase);
        assertThat(response.path("eligibility").path("contentEligible").isBoolean()).isTrue();
        assertThat(response.path("eligibility").path("contentEligible").asBoolean()).isEqualTo(contentEligible);
        assertThat(response.path("externalDisplayEnabled").isBoolean()).isTrue();
        assertThat(response.path("externalDisplayEnabled").asBoolean()).isFalse();
        assertThat(response.path("eligibility").path("displayEligible").isBoolean()).isTrue();
        assertThat(response.path("eligibility").path("displayEligible").asBoolean()).isFalse();
        assertThat(response.path("eligibility").path("blockers").toString()).contains("EXTERNAL_DISPLAY_DISABLED");
    }

    private record Fixture(AdminCookies cookies, long id, ObjectNode request) {}
    private record CampaignSnapshot(List<Map<String, String>> campaign,
                                    List<Map<String, String>> revisions,
                                    List<Map<String, String>> audits) {}
}
