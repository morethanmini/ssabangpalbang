package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

/** Internal snapshot guard only. Even an eligible candidate is NOT published by BE-050. */
@Service @RequiredArgsConstructor
public class ListingReadinessService {
    private final PropertyListingRepository listings;
    private final Clock clock;
    @Transactional(readOnly=true)
    public ListingResponse.Readiness assess(Long id) {
        return listings.row(id).map(r->evaluate(r,clock.instant())).orElseGet(()->new ListingResponse.Readiness(false,List.of("LISTING_UNAVAILABLE")));
    }
    private record IdentityFields(Long id,String complexCode,String name,String address,String districtCode) {}
    static ApartmentIdentity identity(ListingContextRow r) {
        var f=new IdentityFields(r.getApartmentId(),r.getComplexCode(),r.getApartmentName(),r.getApartmentAddress(),r.getDistrictCode());
        return new ApartmentIdentity(f.id(),f.complexCode(),f.name(),f.address(),f.districtCode(),ListingFingerprint.of(f));
    }
    static boolean managed(ListingContextRow r) {
        return r.getBusinessDeletedAt()==null&&r.getBusinessType()==BusinessType.REAL_ESTATE_BROKER
                &&r.getBusinessName()!=null&&!r.getBusinessName().isBlank()&&r.getOfficeDeletedAt()==null;
    }
    static boolean apartmentEligible(ListingContextRow r) {
        return r.getApartmentId()!=null&&r.getApartmentAddress()!=null&&!r.getApartmentAddress().isBlank()
                &&r.getDistrictCode()!=null&&ListingValidation.DISTRICTS.contains(r.getDistrictCode());
    }
    static List<String> contextBlockers(ListingContextRow r,Instant now) {
        var blockers=new ArrayList<String>();
        if(!managed(r)||r.getBusinessStatus()!=BusinessStatus.ACTIVE)blockers.add("BUSINESS_INELIGIBLE");
        if(r.getOfficeDeletedAt()!=null)blockers.add("OFFICE_DELETED");
        var v=r.getOfficeVerification();
        if(r.getOfficeStatus()!=BrokerStatus.VERIFIED||v==null)blockers.add("OFFICE_NOT_VERIFIED");
        if(v!=null&&v.validUntil()!=null&&!now.isBefore(v.validUntil()))blockers.add("VERIFICATION_EXPIRED");
        if(v!=null&&!Objects.equals(r.getConfirmedBusinessVersion(),r.getBusinessVersion()))blockers.add("BUSINESS_CHANGED");
        if(!apartmentEligible(r))blockers.add("APARTMENT_INELIGIBLE");
        var d=r.getOfficeDetails();
        if(d==null||d.serviceRegionCodes()==null||r.getDistrictCode()==null||!d.serviceRegionCodes().contains("11")&&!d.serviceRegionCodes().contains(r.getDistrictCode()))blockers.add("OFFICE_REGION_MISMATCH");
        return blockers;
    }
    static ListingResponse.Readiness evaluate(ListingRow r,Instant now) {
        var blockers=new ArrayList<>(contextBlockers(r,now));
        blockers.addAll(ListingLifecyclePolicy.blockers(r.getLifecycle(),now));
        if(r.getDeletedAt()!=null)blockers.add("LISTING_DELETED");
        if(r.getStatus()!=ListingStatus.ACTIVE)blockers.add("LISTING_NOT_APPROVED");
        var a=r.getApproval();
        if(a==null)blockers.add("APPROVAL_MISSING");
        else {
            if(!Objects.equals(a.businessVersion(),r.getBusinessVersion()))blockers.add("BUSINESS_CHANGED");
            if(!Objects.equals(a.officeVersion(),r.getOfficeVersion()))blockers.add("OFFICE_CHANGED");
            if(!Objects.equals(a.detailsRevision(),r.getDetailsRevision()))blockers.add("DETAILS_CHANGED");
            if(a.apartment()==null||!Objects.equals(a.apartment().fingerprint(),identity(r).fingerprint()))blockers.add("APARTMENT_CHANGED");
        }
        var unique=List.copyOf(new LinkedHashSet<>(blockers));return new ListingResponse.Readiness(unique.isEmpty(),unique);
    }
}
