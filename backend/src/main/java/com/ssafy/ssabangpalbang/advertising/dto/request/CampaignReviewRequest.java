package com.ssafy.ssabangpalbang.advertising.dto.request;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record CampaignReviewRequest(@NotNull @Min(0) Long version,@NotNull @Positive Integer revision,
        @NotNull Decision decision,@NotNull @Valid Checks checks,
        @NotEmpty @Size(max=20) List<@NotBlank @Size(max=500) String> evidenceReferences,
        @NotBlank @Size(max=500) String reason) {
    public CampaignReviewRequest {
        if(evidenceReferences!=null) evidenceReferences=java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(evidenceReferences));
    }
    public enum Decision { APPROVE, REQUEST_CHANGES }
    public record Checks(@NotNull Boolean contract,@NotNull Boolean rights,@NotNull Boolean source,@NotNull Boolean claims) {
        public boolean allConfirmed() {
            return Boolean.TRUE.equals(contract)&&Boolean.TRUE.equals(rights)&&Boolean.TRUE.equals(source)&&Boolean.TRUE.equals(claims);
        }
    }
}
