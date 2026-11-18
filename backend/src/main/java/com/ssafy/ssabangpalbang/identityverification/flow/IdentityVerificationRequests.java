package com.ssafy.ssabangpalbang.identityverification.flow;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;

public final class IdentityVerificationRequests {
    private IdentityVerificationRequests() {}
    public record Start(@NotNull @Pattern(regexp="RESIDENCY") String purpose,
                        @NotNull @AssertTrue Boolean consentAccepted,
                        @NotBlank @Pattern(regexp="[A-Za-z0-9._-]{1,64}") String consentVersion) {
        @JsonAnySetter public void rejectUnknown(String key,JsonNode value){throw new IllegalArgumentException("Unsupported identity request field");}
    }
    public record EmptyAction() {
        @JsonAnySetter public void rejectUnknown(String key,JsonNode value){throw new IllegalArgumentException("Unsupported identity request field");}
    }
}
