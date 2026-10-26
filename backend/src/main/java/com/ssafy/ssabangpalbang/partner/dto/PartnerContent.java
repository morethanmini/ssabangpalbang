package com.ssafy.ssabangpalbang.partner.dto;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Private management content. Media/evidence references are not public URLs. */
public record PartnerContent(String displayName,String introduction,String publicContact,List<WorkCase> workCases,
        PriceGuidance priceGuidance,Contract contract) {
    public PartnerContent {
        displayName=normalize(displayName);introduction=normalize(introduction);publicContact=normalize(publicContact);
        workCases=workCases==null?List.of():Collections.unmodifiableList(new ArrayList<>(workCases));
        priceGuidance=priceGuidance==null?new PriceGuidance(PriceMode.UNKNOWN,null,null,null,null,null):priceGuidance;
    }
    public enum PriceMode {UNKNOWN,FROM,RANGE}
    public record WorkCase(String title,String description,String materialReference,String rightsEvidence) {
        public WorkCase {title=normalize(title);description=normalize(description);materialReference=normalize(materialReference);rightsEvidence=normalize(rightsEvidence);}
    }
    public record PriceGuidance(PriceMode mode,BigDecimal minWon,BigDecimal maxWon,String basis,LocalDate asOf,String source) {
        public PriceGuidance {minWon=number(minWon);maxWon=number(maxWon);basis=normalize(basis);source=normalize(source);}
    }
    public record Contract(String reference,String version,Instant startsAt,Instant endsAt) {
        public Contract {reference=normalize(reference);version=normalize(version);}
    }
    private static String normalize(String s) {return s==null||s.isBlank()?null:s.strip();}
    private static BigDecimal number(BigDecimal n) {return n==null?null:n.stripTrailingZeros();}
}
