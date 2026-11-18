package com.ssafy.ssabangpalbang.advertising.dto.response;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.domain.PresaleCampaign;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.advertising.service.CampaignValidation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Internal content readiness only. No path in this slice enables external delivery. */
public record CampaignEligibility(boolean contentEligible,boolean displayEligible,String phase,List<String> blockers) {
    public static CampaignEligibility evaluate(PresaleCampaign c,CampaignDetails d,boolean businessEligible,Instant now) {
        List<String> reasons=new ArrayList<>();
        if (c.getDeletedAt()!=null) reasons.add("DELETED");
        if (c.getStatus()!=CampaignStatus.APPROVED) reasons.add("NOT_APPROVED");
        if (!Objects.equals(c.getApprovedRevision(),c.getCurrentRevision())) reasons.add("UNREVIEWED_REVISION");
        if (!businessEligible) reasons.add("BUSINESS_INELIGIBLE");
        boolean expired=d.endsAt()!=null && !now.isBefore(d.endsAt());
        boolean scheduled=d.startsAt()!=null && now.isBefore(d.startsAt());
        if (expired) reasons.add("PERIOD_ENDED");
        else {
            try { CampaignValidation.validateSubmission(d,now); }
            catch (BusinessException e) { reasons.add("INCOMPLETE_OR_INVALID_EVIDENCE"); }
        }
        if (scheduled) reasons.add("NOT_STARTED");
        boolean ready=reasons.isEmpty();
        String phase=c.getStatus().name();
        if (c.getDeletedAt()!=null) phase="DELETED";
        else if (expired || c.getStatus()==CampaignStatus.EXPIRED) phase="EXPIRED";
        else if (c.getStatus()==CampaignStatus.APPROVED) phase=ready ? "READY" : scheduled && reasons.size()==1 ? "SCHEDULED" : "BLOCKED";
        reasons.add("EXTERNAL_DISPLAY_DISABLED");
        return new CampaignEligibility(ready,false,phase,List.copyOf(reasons));
    }
}
