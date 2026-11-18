package com.ssafy.ssabangpalbang.businessmetrics;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
public interface PerformanceTargetResolver {
    /** Called after the member lock; lock the business and revalidate the live material/contract. */
    long lockEligible(InquiryKind kind,long resourceId,String placement);
}
