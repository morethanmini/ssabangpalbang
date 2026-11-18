package com.ssafy.ssabangpalbang.inquiry.workflow;
import jakarta.validation.constraints.*;
import java.util.UUID;
public record InquiryAction(@NotNull UUID requestId,@Min(0) long version,@NotBlank String action,
        @Positive long recipientBusinessId,boolean confirmed,@Size(max=40) String reasonCode,
        @Size(max=100) String policyVersion,boolean duplicateChecked,boolean exclusionsChecked) {
    public InquiryAction(UUID requestId,long version,String action,long recipientBusinessId,boolean confirmed) {
        this(requestId,version,action,recipientBusinessId,confirmed,null,null,false,false);
    }
}
