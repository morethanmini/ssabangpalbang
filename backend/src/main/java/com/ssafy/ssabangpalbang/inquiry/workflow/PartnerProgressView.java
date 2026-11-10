package com.ssafy.ssabangpalbang.inquiry.workflow;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.*;
import java.util.*;

public record PartnerProgressView(InquiryView inquiry,String stage,String memberConfirmation,
        String recipientConfirmation,String reviewStatus,String holdReason,LocalDate scheduledDate,
        UUID evidenceReference,Instant lastApprovedAt,boolean billingHold,boolean completionEligible,
        List<History> history,Long nextHistoryBeforeId) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record History(long id,String action,String actorRole,String subject,String reasonCode,
            UUID evidenceReference,LocalDate scheduledDate,Instant at,Long actorAdminId,Long actorMemberId) {}
}
