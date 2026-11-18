package com.ssafy.ssabangpalbang.broker.dto;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/** Private administrative data, not an app/public listing payload. */
public record BrokerDetails(String officeName, String address, String registrationNumber,
        String representativeName, String contactName, String contactPhone, Set<String> serviceRegionCodes) {
    public BrokerDetails {
        officeName=normalize(officeName); address=normalize(address); registrationNumber=normalize(registrationNumber);
        representativeName=normalize(representativeName); contactName=normalize(contactName); contactPhone=normalize(contactPhone);
        // Keep null elements for validation rather than throwing an unhandled constructor error.
        if (serviceRegionCodes != null) {
            var sorted=new TreeSet<String>(java.util.Comparator.nullsFirst(String::compareTo));
            sorted.addAll(serviceRegionCodes);serviceRegionCodes=Collections.unmodifiableSet(sorted);
        }
    }
    private static String normalize(String s) {return s==null || s.isBlank()?null:s.strip();}
}
