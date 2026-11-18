package com.ssafy.ssabangpalbang.partner.service;

import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.partner.domain.*;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor
public class PartnerReadinessService {
    private final PartnerProfileRepository profiles;
    private final Clock clock;
    @Transactional(readOnly=true)
    public PartnerProfileResponse.Readiness assess(Long id) {
        return profiles.findReadiness(id).map(r->evaluate(r.getStatus(),r.getDeletedAt(),r.getApprovedBusinessVersion(),r.getServiceType(),r.getContent(),
                r.getBusinessVersion(),r.getBusinessType(),r.getBusinessStatus(),r.getBusinessDeletedAt(),r.getBusinessName(),clock.instant()))
                .orElseGet(()->new PartnerProfileResponse.Readiness(false,List.of("PROFILE_UNAVAILABLE")));
    }
    static boolean managed(BusinessPartner b,BusinessType type) {
        return b!=null&&b.getDeletedAt()==null&&b.getProfile()!=null&&b.getProfile().getBusinessName()!=null
                &&PartnerValidation.typeAllowed(type)&&b.getProfile().getBusinessType()==type;
    }
    static PartnerProfileResponse.Readiness evaluate(PartnerReadinessRow r,Instant now) {
        return evaluate(r.getStatus(),r.getDeletedAt(),r.getApprovedBusinessVersion(),r.getServiceType(),r.getContent(),
                r.getBusinessVersion(),r.getBusinessType(),r.getBusinessStatus(),r.getBusinessDeletedAt(),r.getBusinessName(),now);
    }
    static PartnerProfileResponse.Readiness evaluate(PartnerProfile p,BusinessPartner b,Instant now) {
        return evaluate(p.getStatus(),p.getDeletedAt(),p.getApprovedBusinessVersion(),p.getServiceType(),p.getContent(),b.getVersion(),
                b.getProfile()==null?null:b.getProfile().getBusinessType(),b.getStatus(),b.getDeletedAt(),
                b.getProfile()==null?null:b.getProfile().getBusinessName(),now);
    }
    private static PartnerProfileResponse.Readiness evaluate(PartnerStatus status,Instant deletedAt,Long approvedVersion,BusinessType type,PartnerContent content,
            Long businessVersion,BusinessType businessType,BusinessStatus businessStatus,Instant businessDeleted,String businessName,Instant now) {
        var blockers=new ArrayList<String>();
        if(deletedAt!=null)blockers.add("PROFILE_DELETED");
        if(status!=PartnerStatus.ACTIVE||approvedVersion==null)blockers.add("PROFILE_NOT_ACTIVE");
        if(businessName==null||businessDeleted!=null||businessStatus!=BusinessStatus.ACTIVE||businessType!=type||!PartnerValidation.typeAllowed(type))blockers.add("BUSINESS_INELIGIBLE");
        if(approvedVersion!=null&&!Objects.equals(approvedVersion,businessVersion))blockers.add("BUSINESS_CHANGED");
        var c=content==null?null:content.contract();
        if(c==null||c.startsAt()==null||c.endsAt()==null)blockers.add("CONTRACT_MISSING");
        else {if(now.isBefore(c.startsAt()))blockers.add("CONTRACT_NOT_STARTED");if(!now.isBefore(c.endsAt()))blockers.add("CONTRACT_EXPIRED");}
        return new PartnerProfileResponse.Readiness(blockers.isEmpty(),blockers);
    }
}
