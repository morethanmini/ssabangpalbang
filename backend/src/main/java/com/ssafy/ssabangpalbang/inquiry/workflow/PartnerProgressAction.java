package com.ssafy.ssabangpalbang.inquiry.workflow;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.UUID;

/** Only structured metadata. No contacts, free-form evidence, prices or provider credentials. */
public record PartnerProgressAction(@NotNull UUID requestId, @NotNull @Min(0) Long version,
        @Positive long recipientBusinessId, @NotBlank @Size(max=40) String action, boolean confirmed,
        @Size(max=40) String reasonCode, UUID evidenceReference, LocalDate scheduledDate) {
    @JsonAnySetter public void rejectUnknown(String key,JsonNode value){throw new IllegalArgumentException("Unsupported partner progress field");}
}
