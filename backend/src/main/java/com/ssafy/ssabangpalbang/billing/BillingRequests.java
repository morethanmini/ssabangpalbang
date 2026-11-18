package com.ssafy.ssabangpalbang.billing;

import java.time.*;
import java.util.UUID;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

public final class BillingRequests {
    private BillingRequests() {}
    public record Contract(UUID requestId, boolean testOnly, BillingTerms terms) {}
    public record Sign(UUID requestId, boolean testOnly, String evidenceReference) {}
    public record Invoice(UUID requestId, boolean testOnly, UUID contractId, LocalDate from, LocalDate to) {}
    public record Action(UUID requestId, @JsonDeserialize(using=BillingJsonNumbers.LongValue.class) long version, boolean testOnly, String action, String evidenceReference) {}
    public record Adjustment(UUID requestId, @JsonDeserialize(using=BillingJsonNumbers.LongValue.class) long version, boolean testOnly,
                             @JsonDeserialize(using=BillingJsonNumbers.LongValue.class) long netDelta, String reason, String evidenceReference) {}
    public record Payment(UUID requestId, @JsonDeserialize(using=BillingJsonNumbers.LongValue.class) long version, boolean testOnly,
                          @JsonDeserialize(using=BillingJsonNumbers.LongValue.class) long amount, Instant receivedAt,
                          String evidenceReference, UUID reversalOf) {}
}
