package com.ssafy.ssabangpalbang.partner.dto;

import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import java.util.*;

public record PartnerDetails(BusinessType serviceType,Set<String> serviceRegionCodes,PartnerContent content) {
    public PartnerDetails {
        if(serviceRegionCodes!=null) {
            var sorted=new TreeSet<String>(Comparator.nullsFirst(String::compareTo));sorted.addAll(serviceRegionCodes);
            serviceRegionCodes=Collections.unmodifiableSet(sorted);
        }
    }
}
