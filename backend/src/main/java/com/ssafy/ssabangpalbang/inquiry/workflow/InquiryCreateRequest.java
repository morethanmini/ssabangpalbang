package com.ssafy.ssabangpalbang.inquiry.workflow;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.UUID;
public record InquiryCreateRequest(@NotNull UUID requestId,@NotNull InquiryKind kind,@Positive long resourceId,
        @Positive long recipientBusinessId,@NotBlank @Size(max=100) String consentVersion,
        boolean agreed,boolean contactConfirmed,
        @NotBlank @Size(max=40) @Pattern(regexp="[^\\p{Cntrl}]+") String displayName,
        @NotNull @Pattern(regexp="01[016789][0-9]{7,8}") String phone,
        @Pattern(regexp="11[0-9]{3}") String desiredDistrict, LocalDate desiredDate,
        @DecimalMin(value="0",inclusive=false) @DecimalMax("1000") @Digits(integer=4,fraction=2) BigDecimal housingAreaSqm,
        @Size(max=500) String requestNote) {
    /** Existing callers and four-field encrypted requests retain their original contract. */
    public InquiryCreateRequest(UUID requestId,InquiryKind kind,long resourceId,long recipientBusinessId,String consentVersion,
            boolean agreed,boolean contactConfirmed,String displayName,String phone,String desiredDistrict,LocalDate desiredDate) {
        this(requestId,kind,resourceId,recipientBusinessId,consentVersion,agreed,contactConfirmed,displayName,phone,desiredDistrict,desiredDate,null,null);
    }
    @Override public String toString(){return "InquiryCreateRequest{kind="+kind+"}";}
}
