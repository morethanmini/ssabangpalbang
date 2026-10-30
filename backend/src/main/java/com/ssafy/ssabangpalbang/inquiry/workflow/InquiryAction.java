package com.ssafy.ssabangpalbang.inquiry.workflow;
import jakarta.validation.constraints.*;
import java.util.UUID;
public record InquiryAction(@NotNull UUID requestId,@Min(0) long version,@NotBlank String action,
        @Positive long recipientBusinessId,boolean confirmed) {}
