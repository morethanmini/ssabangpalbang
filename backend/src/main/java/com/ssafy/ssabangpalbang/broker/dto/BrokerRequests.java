package com.ssafy.ssabangpalbang.broker.dto;

import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class BrokerRequests {
    private BrokerRequests() {}
    public record Create(@NotNull UUID clientRequestId, @NotNull @Positive Long businessId, @NotNull BrokerDetails details) {}
    public record Update(@NotNull @PositiveOrZero Long version, @NotNull BrokerDetails details, @NotBlank String reason) {}
    public record Status(@NotNull @PositiveOrZero Long version, @NotNull BrokerStatus status, @NotBlank String reason) {}
    public record Delete(@NotNull @PositiveOrZero Long version, @NotBlank String reason) {}
    public enum Decision {CONFIRM, NEEDS_CORRECTION, REJECT}
    public record Checks(Boolean registration, Boolean officeIdentity, Boolean representative, Boolean operatingStatus) {
        public boolean allPassed() {return Boolean.TRUE.equals(registration)&&Boolean.TRUE.equals(officeIdentity)
                &&Boolean.TRUE.equals(representative)&&Boolean.TRUE.equals(operatingStatus);}
    }
    public record Review(@NotNull @PositiveOrZero Long version, @NotNull @PositiveOrZero Long businessVersion,
            @NotNull Decision decision, @NotBlank String method, @NotNull List<String> evidenceReferences,
            @NotNull Instant checkedAt, Instant validUntil, Checks checks, @NotBlank String reason) {
        public Review {if(evidenceReferences!=null)evidenceReferences=java.util.Collections.unmodifiableList(new java.util.ArrayList<>(evidenceReferences));}
    }
}
