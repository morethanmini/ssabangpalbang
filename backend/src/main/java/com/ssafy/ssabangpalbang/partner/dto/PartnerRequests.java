package com.ssafy.ssabangpalbang.partner.dto;

import com.ssafy.ssabangpalbang.partner.domain.PartnerStatus;
import jakarta.validation.constraints.*;
import java.util.*;

public final class PartnerRequests {
    private PartnerRequests() {}
    public record Create(@NotNull UUID clientRequestId,@NotNull @Positive Long businessId,@NotNull PartnerDetails details) {}
    public record Update(@NotNull @PositiveOrZero Long version,@NotNull PartnerDetails details,@NotBlank String reason) {}
    public record Status(@NotNull @PositiveOrZero Long version,@NotNull PartnerStatus status,@NotBlank String reason) {}
    public record Delete(@NotNull @PositiveOrZero Long version,@NotBlank String reason) {}
    public enum Decision {APPROVE,NEEDS_CORRECTION,REJECT}
    public record Checks(Boolean contract,Boolean rights,Boolean contact,Boolean priceGuidance) {
        public boolean allPassed() {return Boolean.TRUE.equals(contract)&&Boolean.TRUE.equals(rights)&&Boolean.TRUE.equals(contact)&&Boolean.TRUE.equals(priceGuidance);}
    }
    public record Review(@NotNull @PositiveOrZero Long version,@NotNull @PositiveOrZero Long businessVersion,
            @NotNull Decision decision,Checks checks,@NotNull List<String> evidenceReferences,@NotBlank String reason) {
        public Review {if(evidenceReferences!=null)evidenceReferences=Collections.unmodifiableList(new ArrayList<>(evidenceReferences));}
    }
}
