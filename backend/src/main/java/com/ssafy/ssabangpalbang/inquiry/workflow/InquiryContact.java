package com.ssafy.ssabangpalbang.inquiry.workflow;
import java.time.LocalDate;
/** Returned only from audited administrator BM contact access, never list/status/event payloads. */
public record InquiryContact(String displayName,String phone,String desiredDistrict,LocalDate desiredDate) {
    @Override public String toString(){return "InquiryContact{redacted}";}
}
