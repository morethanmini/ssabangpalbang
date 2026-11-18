package com.ssafy.ssabangpalbang.billing;

import org.junit.jupiter.api.Test;
import java.math.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class PresaleReconciliationTest {
    final LocalDate from=LocalDate.of(2026,11,1),to=LocalDate.of(2026,12,1);
    final Instant start=Instant.parse("2026-10-31T15:00:00Z"),end=Instant.parse("2026-11-30T15:00:00Z");
    final UUID contractId=UUID.randomUUID();
    BillingViews.Contract contract() {
        var terms=new BillingTerms("PRESALE",17,"synthetic-contract","v1",from,to,10000L,1000,RoundingMode.DOWN,
            "scope","cycle","duplicate","objection","adjustment",null,"evidence");
        return new BillingViews.Contract(contractId,8,true,terms,true,start,"signature",start);
    }
    BillingViews.Invoice invoice(long quantity,long originalNet,long originalTax,long net,long tax) {
        return new BillingViews.Invoice(UUID.randomUUID(),contractId,8,true,from,to,quantity,originalNet,originalTax,net,tax,net+tax,
            0,net+tax,"DRAFT",0,null,start,List.of(),List.of(),List.of(),List.of());
    }
    PresaleReconciliation.Campaign campaign(String reference,String version,String region,BigDecimal budget) {
        return new PresaleReconciliation.Campaign(17,2,1,"APPROVED",false,region,start,end,reference,version,start,end,budget);
    }
    @Test void comparesOriginalPeriodFeeNotManuallyAdjustedBalance() {
        var result=PresaleReconciliation.compare(contract(),invoice(1,10000,1000,8000,800),campaign("synthetic-contract","v1","11680",new BigDecimal("9000")));
        assertThat(result.mismatches()).isEmpty();
        assertThat(result.expectedOriginal()).isEqualTo(new BillingAmounts(10000,1000,11000));
        assertThat(result.budgetStatus()).isEqualTo("WITHIN_LIMIT");
    }
    @Test void clicksCannotSubstituteForOneContractPeriod() {
        var result=PresaleReconciliation.compare(contract(),invoice(2,20000,2000,20000,2000),campaign("synthetic-contract","v1","11680",null));
        assertThat(result.mismatches()).contains("QUANTITY_MISMATCH","ORIGINAL_AMOUNT_MISMATCH");
    }
    @Test void currentCampaignMustReferenceTheSameContractAndSeoulRegion() {
        var result=PresaleReconciliation.compare(contract(),invoice(1,10000,1000,10000,1000),campaign("other-contract","v2","41110",null));
        assertThat(result.mismatches()).contains("CAMPAIGN_CONTRACT_MISMATCH","REGION_MISMATCH");
    }
    @Test void kstHalfOpenContractPeriodMustContainTheWholeInvoice() {
        var c=campaign("synthetic-contract","v1","11680",null);
        var shorter=new PresaleReconciliation.Campaign(c.id(),2,1,c.status(),false,c.regionCode(),start,end,c.contractReference(),c.contractVersion(),start.plusSeconds(1),end,null);
        assertThat(PresaleReconciliation.compare(contract(),invoice(1,10000,1000,10000,1000),shorter).mismatches()).contains("CAMPAIGN_PERIOD_MISMATCH");
    }
    @Test void approvedBudgetCapIncludesTaxRatherThanTreatingItAsUnknown() {
        var i=invoice(1,10000,1000,10000,1000);
        assertThat(PresaleReconciliation.compare(contract(),i,campaign("synthetic-contract","v1","11",new BigDecimal("10500"))).budgetStatus()).isEqualTo("EXCEEDED");
        assertThat(PresaleReconciliation.compare(contract(),i,campaign("synthetic-contract","v1","11",new BigDecimal("9999"))).budgetStatus()).isEqualTo("EXCEEDED");
        assertThat(PresaleReconciliation.compare(contract(),i,campaign("synthetic-contract","v1","11",new BigDecimal("11000"))).budgetStatus()).isEqualTo("WITHIN_LIMIT");
        assertThat(PresaleReconciliation.compare(contract(),i,campaign("synthetic-contract","v1","11",null)).budgetStatus()).isEqualTo("NOT_SPECIFIED");
    }
    @Test void missingCampaignCannotBeReportedAsMatchingEvidence() {
        assertThat(PresaleReconciliation.compare(contract(),invoice(1,10000,1000,10000,1000),null).mismatches()).contains("CAMPAIGN_SOURCE_MISSING");
    }
    @Test void shorterDeliveryWindowIsExplicitlyFlaggedWithoutProratingTheContract() {
        var c=campaign("synthetic-contract","v1","11680",null);
        var shorter=new PresaleReconciliation.Campaign(c.id(),2,1,c.status(),false,c.regionCode(),start.plusSeconds(1),end,
            c.contractReference(),c.contractVersion(),start,end,null);
        var result=PresaleReconciliation.compare(contract(),invoice(1,10000,1000,10000,1000),shorter);
        assertThat(result.mismatches()).contains("CAMPAIGN_DELIVERY_PERIOD_REVIEW_REQUIRED");
        assertThat(result.expectedOriginal()).isEqualTo(new BillingAmounts(10000,1000,11000));
    }
}
