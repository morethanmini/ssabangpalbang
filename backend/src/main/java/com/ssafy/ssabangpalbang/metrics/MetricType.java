package com.ssafy.ssabangpalbang.metrics;

/** Client observations are never accounting facts. No free-text attributes are accepted. */
public enum MetricType {
    ONBOARDING_COMPLETED(false), STUDY_JOINED(false), FIELD_RECORD_CREATED(false),
    REPORT_COMPLETED(false), REPORT_PUBLISHED(false), REPORT_VIEW(true), APP_RETURN(true),
    AD_IMPRESSION(true), AD_CLICK(true), AD_DETAIL_VIEW(true),
    INQUIRY_RECEIVED(false), INQUIRY_DELIVERED(false), INQUIRY_ACCEPTED(false),
    INQUIRY_VALID(false), INQUIRY_COMPLETED(false), CONTRACT_SIGNED(false),
    INVOICE_ISSUED(false), PAYMENT_RECEIVED(false);
    private final boolean clientAllowed;
    MetricType(boolean clientAllowed) { this.clientAllowed=clientAllowed; }
    public boolean clientAllowed() { return clientAllowed; }
}
