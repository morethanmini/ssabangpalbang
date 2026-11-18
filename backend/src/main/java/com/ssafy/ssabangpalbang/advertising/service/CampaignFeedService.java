package com.ssafy.ssabangpalbang.advertising.service;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignFeedQuery;
import com.ssafy.ssabangpalbang.advertising.dto.response.*;
import com.ssafy.ssabangpalbang.advertising.repository.*;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service @RequiredArgsConstructor
public class CampaignFeedService {
    private final AdminBmAccessService access;
    private final PresaleCampaignRepository campaigns;
    private final Clock clock;

    /** App contract only: no database read and no feature flag can enable delivery in this slice. */
    public CampaignFeedResponse disabled(CampaignFeedQuery query) {
        validate(query);
        return response("DISABLED",now(),List.of(),null,false);
    }

    @Transactional // current BM grant check takes row locks; PostgreSQL read-only transactions cannot do that
    public CampaignFeedResponse preview(CampaignFeedQuery query) {
        access.requireActiveBmAdmin();
        validate(query);
        Instant now=now();
        var scanned=campaigns.scanFeed(query.beforeId(),PageRequest.of(0,query.pageSize()+1));
        boolean hasMore=scanned.size()>query.pageSize();
        var page=hasMore ? scanned.subList(0,query.pageSize()) : scanned;
        List<CampaignFeedItem> items=new ArrayList<>();
        for(var row:page) {
            var d=row.revision().getDetails();
            if(d==null || !CampaignEligibility.evaluate(row.campaign(),d,true,now).contentEligible()
                    || !d.placements().contains(query.placement())
                    || d.longitude()<query.west() || d.longitude()>query.east()
                    || d.latitude()<query.south() || d.latitude()>query.north()
                    || row.business().getProfile().getBusinessName().isBlank()) continue;
            items.add(new CampaignFeedItem(row.campaign().getId(),row.revision().getRevision(),
                    "presale-"+row.campaign().getId(),"PRESALE",d.type(),row.business().getProfile().getBusinessName(),
                    d.title(),d.description(),"분양 정보 보기","APPROVED",true,d.startsAt(),d.endsAt(),
                    d.placements().stream().map(p->p.name().toLowerCase(Locale.ROOT)).sorted().toList(),
                    List.of(d.regionCode()),new CampaignFeedItem.Location(d.longitude(),d.latitude())));
        }
        Long next=hasMore ? page.get(page.size()-1).campaign().getId() : null;
        return response("ADMIN_PREVIEW",now,items,next,hasMore);
    }
    private CampaignFeedResponse response(String mode,Instant now,List<CampaignFeedItem> items,Long next,boolean hasMore) {
        return new CampaignFeedResponse(mode,false,now,items,next,hasMore,new CampaignFeedResponse.Policy(null,null,null));
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private void validate(CampaignFeedQuery query) {
        if(query==null)throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        query.validate();
    }
}
