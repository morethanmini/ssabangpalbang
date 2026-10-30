package com.ssafy.ssabangpalbang.inquiry.workflow;
import java.time.Instant;
import java.util.UUID;
/** Never exposes contact ciphertext or its fingerprint; billing remains unimplemented/false. */
public record InquiryView(UUID id,long businessId,String kind,long resourceId,String lifecycle,String contactStatus,
        String deliveryStatus,Instant receivedAt,Instant deliveredAt,long version,String deletionFollowUp,boolean billingCandidate) {}
