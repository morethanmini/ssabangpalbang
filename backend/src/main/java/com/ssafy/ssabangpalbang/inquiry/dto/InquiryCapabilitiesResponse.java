package com.ssafy.ssabangpalbang.inquiry.dto;

import java.util.List;

/** Capability metadata, never a successful intake or a consent receipt. */
public record InquiryCapabilitiesResponse(String availability, boolean intakeEnabled, boolean deliveryEnabled,
        boolean billingEnabled, String deliveryMode, String contactCheckMode, int unprocessedMaxDays,
        List<String> blockedReasons) {
    public InquiryCapabilitiesResponse {
        blockedReasons = List.copyOf(blockedReasons);
    }
}
