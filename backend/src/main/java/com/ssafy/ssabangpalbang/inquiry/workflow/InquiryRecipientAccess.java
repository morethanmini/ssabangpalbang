package com.ssafy.ssabangpalbang.inquiry.workflow;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
public interface InquiryRecipientAccess {
    void requireEligible(InquiryKind kind,long resourceId,long businessId);
}
