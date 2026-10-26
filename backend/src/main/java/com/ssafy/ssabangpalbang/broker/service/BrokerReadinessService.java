package com.ssafy.ssabangpalbang.broker.service;

import com.ssafy.ssabangpalbang.broker.domain.*;
import com.ssafy.ssabangpalbang.broker.dto.BrokerOfficeResponse.Readiness;
import com.ssafy.ssabangpalbang.broker.repository.BrokerOfficeRepository;
import com.ssafy.ssabangpalbang.business.domain.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

/** Internal guard for BE-050. This is not a public endpoint or legal certification. */
@Service @RequiredArgsConstructor
public class BrokerReadinessService {
    private final BrokerOfficeRepository offices;
    private final Clock clock;
    @Transactional(readOnly=true)
    public Readiness assess(Long id) {
        return offices.findView(id).map(o->evaluate(o,o.getBusiness(),clock.instant()))
                .orElseGet(()->new Readiness(false,List.of("OFFICE_UNAVAILABLE")));
    }
    static boolean managedBroker(BusinessPartner b) {
        return b!=null&&b.getDeletedAt()==null&&b.getProfile()!=null&&b.getProfile().getBusinessName()!=null
                &&b.getProfile().getBusinessType()==BusinessType.REAL_ESTATE_BROKER;
    }
    static Readiness evaluate(BrokerOffice o,BusinessPartner b,Instant now) {
        var blockers=new ArrayList<String>();
        if(o.getDeletedAt()!=null)blockers.add("OFFICE_DELETED");
        if(o.getStatus()!=BrokerStatus.VERIFIED||o.getVerification()==null)blockers.add("OFFICE_NOT_VERIFIED");
        if(!managedBroker(b)||!b.isDisplayEligible())blockers.add("BUSINESS_INELIGIBLE");
        if(o.getVerification()!=null&&b!=null&&!Objects.equals(o.getConfirmedBusinessVersion(),b.getVersion()))blockers.add("BUSINESS_CHANGED");
        if(o.getVerification()!=null&&o.getVerification().validUntil()!=null&&!now.isBefore(o.getVerification().validUntil()))blockers.add("VERIFICATION_EXPIRED");
        return new Readiness(blockers.isEmpty(),blockers);
    }
}
