package com.ssafy.ssabangpalbang.partner.service;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.repository.*;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service @RequiredArgsConstructor
public class PartnerFeedService {
    private final AdminBmAccessService access;
    private final PartnerProfileRepository profiles;
    private final Clock clock;

    @Transactional(readOnly=true)
    public PartnerFeedResponse disabled(PartnerFeedQuery query) {
        String district=district(query);
        return response("DISABLED",query,district,now(),List.of(),null,false);
    }
    @Transactional // BM grant rechecks take row locks; this cannot be a read-only PostgreSQL transaction.
    public PartnerFeedResponse preview(PartnerFeedQuery query) {
        access.requireActiveBmAdmin();String district=district(query);Instant now=now();
        var scanned=profiles.scanFeed(query.beforeId(),query.serviceType(),district,PageRequest.of(0,query.pageSize()+1));
        boolean more=scanned.size()>query.pageSize();var page=more?scanned.subList(0,query.pageSize()):scanned;
        List<PartnerFeedItem> items=new ArrayList<>();
        for(var row:page) {
            if(row.getApprovedAt()==null||!PartnerReadinessService.evaluate(row,now).candidateEligible())continue;
            try {PartnerValidation.submission(new PartnerDetails(row.getServiceType(),Set.of(district),row.getContent()),now);}
            catch(BusinessException invalid){continue;}
            var c=row.getContent();var price=c.priceGuidance();var contract=c.contract();
            items.add(new PartnerFeedItem(row.getId(),"partner-"+row.getId(),"SERVICE",row.getServiceType(),row.getBusinessName(),
                    c.displayName(),c.introduction(),"제휴 업체 보기",List.of(district),contract.startsAt(),contract.endsAt(),
                    new PartnerFeedItem.PriceGuidance(price.mode(),price.minWon(),price.maxWon(),price.basis(),price.asOf()),
                    new PartnerFeedItem.ReviewSummary("NONE",0,null),false,false));
        }
        Long next=more?page.get(page.size()-1).getId():null;
        return response("ADMIN_PREVIEW",query,district,now,items,next,more);
    }
    private String district(PartnerFeedQuery query) {
        if(query==null)PartnerValidation.invalid();query.validate();
        String district=profiles.findApartmentDistrict(query.apartmentId()).orElseThrow(()->new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));
        if(district.length()!=5)PartnerValidation.invalid();PartnerValidation.filters(null,district);return district;
    }
    private PartnerFeedResponse response(String mode,PartnerFeedQuery q,String district,Instant now,List<PartnerFeedItem> items,Long next,boolean more) {
        return new PartnerFeedResponse(mode,false,now,q.apartmentId(),district,items,next,more,new PartnerFeedResponse.Policy(null,null));
    }
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
}
