package com.ssafy.ssabangpalbang.inquiry.workflow;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.UUID;
public record InquiryCreateRequest(@NotNull UUID requestId,@NotNull InquiryKind kind,@Positive long resourceId,
        @Positive long recipientBusinessId,@NotBlank @Size(max=100) String consentVersion,
        boolean agreed,boolean contactConfirmed,
        @NotBlank @Size(max=40) @Pattern(regexp="[^\\p{Cntrl}]+") String displayName,
        @NotNull @Pattern(regexp="01[016789][0-9]{7,8}") String phone,
        @Pattern(regexp="11[0-9]{3}") String desiredDistrict, LocalDate desiredDate) {
    @Override public String toString(){return "InquiryCreateRequest{kind="+kind+"}";}
}
