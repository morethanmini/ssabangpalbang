package com.ssafy.ssabangpalbang.inquiry.workflow;
import java.time.Instant;
import java.util.UUID;
/** Never exposes contact ciphertext/fingerprint. Candidate is eligibility, never an invoice/payment. */
public record InquiryView(UUID id,long businessId,String kind,long resourceId,String lifecycle,String contactStatus,
        String deliveryStatus,Instant receivedAt,Instant deliveredAt,long version,String deletionFollowUp,boolean billingCandidate,
        String acceptanceStatus,Instant acceptedAt,Instant rejectedAt,String validityStatus,String validityReason,
        String qualificationPolicyVersion,Instant reviewedAt,Instant qualifiedAt,String recipientName) {}
