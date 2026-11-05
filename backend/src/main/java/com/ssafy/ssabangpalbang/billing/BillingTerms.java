package com.ssafy.ssabangpalbang.billing;

import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Set;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/** References are opaque internal document IDs, never names, contacts, URLs or credentials. */
public record BillingTerms(String kind, @JsonDeserialize(using=BillingJsonNumbers.LongValue.class) long resourceId, String reference, String version,
        LocalDate startsOn, LocalDate endsOn, @JsonDeserialize(using=BillingJsonNumbers.LongValue.class) Long unitPriceKrw,
        @JsonDeserialize(using=BillingJsonNumbers.IntValue.class) Integer vatBps, RoundingMode taxRounding,
        String scopeReference, String billingCycleReference, String duplicatePolicyReference,
        String objectionPolicyReference, String adjustmentPolicyReference, String qualificationPolicyVersion,
        String evidenceReference) {
    public BillingTerms {
        if (kind == null || !Set.of("PRESALE", "MOVING", "INTERIOR", "BROKER").contains(kind)
                || resourceId <= 0 || !token(reference) || !token(version)
                || startsOn == null || endsOn == null || !startsOn.isBefore(endsOn)
                || endsOn.isAfter(startsOn.plusYears(5))
                || (unitPriceKrw != null && (unitPriceKrw < 0 || unitPriceKrw > 1_000_000_000_000L))
                || (vatBps != null && (vatBps < 0 || vatBps > 10000))
                || (taxRounding != null && taxRounding != RoundingMode.DOWN && taxRounding != RoundingMode.HALF_UP))
            throw new IllegalArgumentException("Invalid contract terms");
        for (String ref : new String[]{scopeReference, billingCycleReference, duplicatePolicyReference,
                objectionPolicyReference, adjustmentPolicyReference, qualificationPolicyVersion, evidenceReference})
            if (ref != null && !token(ref)) throw new IllegalArgumentException("Invalid evidence reference");
    }
    public boolean perLead() { return "MOVING".equals(kind) || "INTERIOR".equals(kind); }
    public boolean complete() {
        return unitPriceKrw != null && vatBps != null && taxRounding != null
                && token(scopeReference) && token(billingCycleReference) && token(duplicatePolicyReference)
                && token(objectionPolicyReference) && token(adjustmentPolicyReference) && token(evidenceReference)
                && (!perLead() || token(qualificationPolicyVersion));
    }
    public BillingAmounts amounts(long quantity) {
        if (!complete()) throw new IllegalArgumentException("Contract policies incomplete");
        return BillingAmounts.calculate(unitPriceKrw, quantity, vatBps, taxRounding);
    }
    public static boolean token(String value) { return value != null && value.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}"); }
}
