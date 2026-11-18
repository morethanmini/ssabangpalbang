package com.ssafy.ssabangpalbang.billing;

import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;

public final class BillingViews {
    private BillingViews() {}
    public record Capability(boolean enabled, boolean liveBillingEnabled, String mode) {}
    public record Contract(UUID id, long businessId, boolean testOnly, BillingTerms terms, boolean complete,
                           Instant signedAt, String signatureEvidence, Instant createdAt) {}
    public record Source(UUID id, long version, Instant qualifiedAt, String policyVersion) {}
    public record Estimate(long quantity, BillingAmounts amounts, List<Source> sources) {
        public Estimate { sources=List.copyOf(sources); }
    }
    public record Adjustment(UUID id, long netDelta, long taxDelta, String reason, String evidenceReference, Instant createdAt) {}
    public record Payment(UUID id, long amount, Instant receivedAt, String evidenceReference, UUID reversalOf) {}
    public record Operation(long id, String action, long actorAdminId, Instant createdAt, String evidenceReference,
                            JsonNode before, JsonNode after) {}
    public record Invoice(UUID id, UUID contractId, long businessId, boolean testOnly, LocalDate from, LocalDate to,
                          long quantity, long originalNet, long originalTax, long net, long tax, long total,
                          long paid, long balance, String state, long version, Instant issuedAt, Instant createdAt,
                          List<Source> sources, List<Adjustment> adjustments, List<Payment> payments, List<String> holdReasons) {
        public Invoice {sources=List.copyOf(sources);adjustments=List.copyOf(adjustments);payments=List.copyOf(payments);holdReasons=List.copyOf(holdReasons);}
    }
}
