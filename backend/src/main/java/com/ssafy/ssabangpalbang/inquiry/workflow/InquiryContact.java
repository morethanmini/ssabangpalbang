package com.ssafy.ssabangpalbang.inquiry.workflow;
import java.time.LocalDate;
import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonInclude;
/** Returned only from audited administrator BM contact access, never list/status/event payloads. */
public record InquiryContact(String displayName,String phone,String desiredDistrict,LocalDate desiredDate,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal housingAreaSqm,
        @JsonInclude(JsonInclude.Include.NON_NULL) String requestNote) {
    public InquiryContact(String displayName,String phone,String desiredDistrict,LocalDate desiredDate) {
        this(displayName,phone,desiredDistrict,desiredDate,null,null);
    }
    @Override public String toString(){return "InquiryContact{redacted}";}
}
