package com.ssafy.ssabangpalbang.inquiry.workflow;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
public interface InquiryRecipientAccess {
    /** Existing eligibility-only operations do not reclassify historical requests by geography. */
    default void requireEligible(InquiryKind kind,long resourceId,long businessId) {
        requireEligible(kind,resourceId,businessId,null);
    }
    /** New partner admission additionally checks the explicitly requested district. */
    void requireEligible(InquiryKind kind,long resourceId,long businessId,String desiredDistrict);
}
