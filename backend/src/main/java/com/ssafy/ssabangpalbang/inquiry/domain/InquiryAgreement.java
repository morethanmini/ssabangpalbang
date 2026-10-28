package com.ssafy.ssabangpalbang.inquiry.domain;

import java.time.Instant;

/** Consent context only; not stored evidence or permission to disclose personal data. */
public record InquiryAgreement(long recipientBusinessId, InquiryKind kind, String consentVersion, Instant consentedAt) {
    public InquiryAgreement {
        if (recipientBusinessId <= 0 || kind == null || consentVersion == null
                || consentVersion.isBlank() || consentVersion.length() > 100 || consentedAt == null) {
            throw new IllegalArgumentException("Invalid inquiry agreement");
        }
    }
}
