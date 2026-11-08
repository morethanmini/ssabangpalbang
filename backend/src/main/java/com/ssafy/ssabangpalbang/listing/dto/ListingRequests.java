package com.ssafy.ssabangpalbang.listing.dto;

import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import jakarta.validation.constraints.*;
import java.util.*;
import java.time.*;

public final class ListingRequests {
    private ListingRequests() {}
    public record Create(@NotNull UUID clientRequestId,@NotNull @Positive Long officeId,@NotBlank String sourceReference,@NotNull ListingDetails details) {
        public Create {sourceReference=ListingContent.clean(sourceReference);}
    }
    public record Update(@NotNull @PositiveOrZero Long version,@NotNull ListingDetails details,@NotBlank String reason) {}
    public record Status(@NotNull @PositiveOrZero Long version,@NotNull ListingStatus status,@NotBlank String reason) {}
    public record Delete(@NotNull @PositiveOrZero Long version,@NotBlank String reason) {}
    public record Lifecycle(@NotNull @PositiveOrZero Long version,@NotNull ListingLifecycle.Action action,
            Instant confirmationDueAt,Instant expiresAt,LocalDate confirmedOn,String evidenceReference,@NotBlank String reason) {}
    public enum Decision {APPROVE, NEEDS_CORRECTION, REJECT}
    public record Checks(Boolean source,Boolean apartmentMapping,Boolean rights,Boolean pricing,Boolean requiredInformation,Boolean publicContact) {
        public boolean allPassed() {return Boolean.TRUE.equals(source)&&Boolean.TRUE.equals(apartmentMapping)&&Boolean.TRUE.equals(rights)
                &&Boolean.TRUE.equals(pricing)&&Boolean.TRUE.equals(requiredInformation)&&Boolean.TRUE.equals(publicContact);}
    }
    public record Review(@NotNull @PositiveOrZero Long version,@NotNull @PositiveOrZero Long businessVersion,
            @NotNull @PositiveOrZero Long officeVersion,@NotBlank String apartmentFingerprint,@NotNull Decision decision,
            Checks checks,@NotNull List<String> evidenceReferences,@NotBlank String reason) {
        public Review {if(evidenceReferences!=null)evidenceReferences=Collections.unmodifiableList(new ArrayList<>(evidenceReferences));}
    }
}
