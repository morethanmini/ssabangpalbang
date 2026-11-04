package com.ssafy.ssabangpalbang.billing;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Evidence comparison only: never authorizes collection, delivery or a commercial policy. */
public final class PresaleReconciliation {
    private PresaleReconciliation() {}
    private static final ZoneId KST=ZoneId.of("Asia/Seoul");
    private static final Set<String> SEOUL=Set.of("11","11110","11140","11170","11200","11215","11230",
        "11260","11290","11305","11320","11350","11380","11410","11440","11470","11500",
        "11530","11545","11560","11590","11620","11650","11680","11710","11740");

    public record Campaign(long id,long version,int revision,String status,boolean deleted,String regionCode,
        Instant startsAt,Instant endsAt,String contractReference,String contractVersion,
        Instant contractStartsAt,Instant contractEndsAt,BigDecimal budgetWon) {}
    public record Checks(BillingAmounts expectedOriginal,List<String> mismatches,String budgetStatus) {
        public Checks { mismatches=List.copyOf(mismatches); }
    }

    public static Checks compare(BillingViews.Contract contract,BillingViews.Invoice invoice,Campaign campaign) {
        var t=contract.terms();
        if(!"PRESALE".equals(t.kind())||!t.complete())throw new IllegalArgumentException("Complete presale contract required");
        var expected=t.amounts(1);var mismatches=new ArrayList<String>();
        if(!invoice.contractId().equals(contract.id())||invoice.businessId()!=contract.businessId())mismatches.add("INVOICE_CONTRACT_MISMATCH");
        if(!invoice.from().equals(t.startsOn())||!invoice.to().equals(t.endsOn()))mismatches.add("INVOICE_PERIOD_MISMATCH");
        if(invoice.quantity()!=1)mismatches.add("QUANTITY_MISMATCH");
        if(invoice.originalNet()!=expected.net()||invoice.originalTax()!=expected.tax())mismatches.add("ORIGINAL_AMOUNT_MISMATCH");
        if(campaign==null) {
            mismatches.add("CAMPAIGN_SOURCE_MISSING");return new Checks(expected,mismatches,"NOT_SPECIFIED");
        }
        if(campaign.id()!=t.resourceId())mismatches.add("CAMPAIGN_ID_MISMATCH");
        if(campaign.regionCode()==null||!SEOUL.contains(campaign.regionCode()))mismatches.add("REGION_MISMATCH");
        if(!Objects.equals(campaign.contractReference(),t.reference())||!Objects.equals(campaign.contractVersion(),t.version()))
            mismatches.add("CAMPAIGN_CONTRACT_MISMATCH");
        Instant from=invoice.from().atStartOfDay(KST).toInstant(),to=invoice.to().atStartOfDay(KST).toInstant();
        if(campaign.contractStartsAt()==null||campaign.contractEndsAt()==null
                ||from.isBefore(campaign.contractStartsAt())||to.isAfter(campaign.contractEndsAt()))mismatches.add("CAMPAIGN_PERIOD_MISMATCH");
        if(campaign.startsAt()==null||campaign.endsAt()==null||!campaign.startsAt().isBefore(campaign.endsAt())
                ||from.isBefore(campaign.startsAt())||to.isAfter(campaign.endsAt()))
            mismatches.add("CAMPAIGN_DELIVERY_PERIOD_REVIEW_REQUIRED");
        String budget="NOT_SPECIFIED";
        if(campaign.budgetWon()!=null) {
            if(campaign.budgetWon().compareTo(BigDecimal.valueOf(invoice.net()))<0)budget="EXCEEDED";
            else if(campaign.budgetWon().compareTo(BigDecimal.valueOf(invoice.total()))<0)budget="TAX_BASIS_PENDING";
            else budget="WITHIN_LIMIT";
        }
        return new Checks(expected,mismatches,budget);
    }
}
