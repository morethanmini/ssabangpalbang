package com.ssafy.ssabangpalbang.listing.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Provider supplied asking-price information, never an actual transaction. */
public record ListingContent(String title, TradeType tradeType, BigDecimal exclusiveArea, String floorDescription,
        Price price, String moveInDescription, LocalDate confirmedOn, String publicContact, List<Photo> photos,
        String sourceEvidence, String advertisingInformation) {
    public enum TradeType { SALE, JEONSE, MONTHLY_RENT }
    public ListingContent {
        title=clean(title);exclusiveArea=number(exclusiveArea);floorDescription=clean(floorDescription);
        moveInDescription=clean(moveInDescription);publicContact=clean(publicContact);
        sourceEvidence=clean(sourceEvidence);advertisingInformation=clean(advertisingInformation);
        photos=photos==null?List.of():Collections.unmodifiableList(new ArrayList<>(photos));
    }
    public record Price(BigDecimal saleWon, BigDecimal depositWon, BigDecimal monthlyRentWon) {
        public Price {saleWon=number(saleWon);depositWon=number(depositWon);monthlyRentWon=number(monthlyRentWon);}
    }
    public record Photo(String materialReference,String rightsEvidence) {
        public Photo {materialReference=clean(materialReference);rightsEvidence=clean(rightsEvidence);}
    }
    public ListingContent withConfirmedOn(LocalDate date) {
        return new ListingContent(title,tradeType,exclusiveArea,floorDescription,price,moveInDescription,date,publicContact,photos,sourceEvidence,advertisingInformation);
    }
    static String clean(String s) {return s==null||s.isBlank()?null:s.strip();}
    static BigDecimal number(BigDecimal n) {return n==null?null:n.stripTrailingZeros();}
}
