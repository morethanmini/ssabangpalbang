package com.ssafy.ssabangpalbang.advertising;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.domain.PresaleCampaign;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignEligibility;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static com.ssafy.ssabangpalbang.advertising.CampaignFixtures.*;

class CampaignLifecycleTest {
    static PresaleCampaign draft() { return PresaleCampaign.draft(10L,1L,UUID.randomUUID(),"fingerprint",NOW); }
    static PresaleCampaign approved() {
        var campaign=draft(); campaign.changeStatus(CampaignStatus.PENDING_REVIEW,1L,NOW); campaign.approve(1,1L,NOW);
        return campaign;
    }

    @Test
    void approvalRequiresPendingAndTheCurrentRevision() {
        var campaign=draft();
        assertThatThrownBy(() -> campaign.approve(1,1L,NOW)).isInstanceOf(BusinessException.class);
        campaign.changeStatus(CampaignStatus.PENDING_REVIEW,1L,NOW);
        assertThatThrownBy(() -> campaign.approve(2,1L,NOW)).isInstanceOf(BusinessException.class);
        campaign.approve(1,1L,NOW);
        assertThat(campaign.getApprovedRevision()).isEqualTo(1);
        assertThat(campaign.getStatus()).isEqualTo(CampaignStatus.APPROVED);
    }

    @Test
    void editingInvalidatesApprovalAndRequiresReviewAgain() {
        var campaign=approved();
        campaign.edit(1L,NOW.plusSeconds(1));
        assertThat(campaign.getCurrentRevision()).isEqualTo(2);
        assertThat(campaign.getApprovedRevision()).isNull();
        assertThat(campaign.getStatus()).isEqualTo(CampaignStatus.DRAFT);
    }

    @Test
    void suspendedAndExpiredCannotBypassReReview() {
        for (var status : new CampaignStatus[]{CampaignStatus.SUSPENDED,CampaignStatus.EXPIRED}) {
            var campaign=approved(); campaign.changeStatus(status,1L,NOW);
            assertThatThrownBy(() -> campaign.changeStatus(CampaignStatus.APPROVED,1L,NOW)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> campaign.approve(1,1L,NOW)).isInstanceOf(BusinessException.class);
            campaign.changeStatus(CampaignStatus.PENDING_REVIEW,1L,NOW);
            campaign.approve(1,1L,NOW);
            assertThat(campaign.getStatus()).isEqualTo(CampaignStatus.APPROVED);
        }
    }

    @Test
    void timeBoundariesAndCurrentBusinessAreRecheckedButExternalDisplayStaysDisabled() {
        var campaign=approved();
        assertThat(CampaignEligibility.evaluate(campaign,complete(),true,START.minusNanos(1000)).phase()).isEqualTo("SCHEDULED");
        var atStart=CampaignEligibility.evaluate(campaign,complete(),true,START);
        assertThat(atStart.contentEligible()).isTrue();
        assertThat(atStart.displayEligible()).isFalse();
        assertThat(atStart.blockers()).contains("EXTERNAL_DISPLAY_DISABLED");
        assertThat(CampaignEligibility.evaluate(campaign,complete(),true,END.minusNanos(1000)).contentEligible()).isTrue();
        assertThat(CampaignEligibility.evaluate(campaign,complete(),true,END).phase()).isEqualTo("EXPIRED");
        assertThat(CampaignEligibility.evaluate(campaign,complete(),false,START).blockers()).contains("BUSINESS_INELIGIBLE");
        campaign.softDelete(1L,NOW);
        assertThat(CampaignEligibility.evaluate(campaign,complete(),true,START).contentEligible()).isFalse();
        assertThatThrownBy(() -> campaign.edit(1L,NOW)).isInstanceOf(BusinessException.class);
    }
}
