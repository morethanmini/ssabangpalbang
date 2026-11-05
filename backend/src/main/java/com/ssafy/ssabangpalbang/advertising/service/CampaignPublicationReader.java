package com.ssafy.ssabangpalbang.advertising.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignFeedQuery;
import com.ssafy.ssabangpalbang.advertising.dto.response.*;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** JDBC snapshots avoid an OpenEntityManagerInView first-level cache across the photo I/O boundary. */
@Component
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ,propagation=Propagation.REQUIRES_NEW)
public class CampaignPublicationReader {
    private static final String CANDIDATES="""
            SELECT c.id,c.row_version,c.current_revision,r.details::text,b.business_name,c.business_id
            FROM presale_campaign c
            JOIN presale_campaign_revision r ON r.campaign_id=c.id AND r.revision=c.current_revision
            JOIN business_account b ON b.id=c.business_id
            WHERE c.deleted_at IS NULL AND c.status='APPROVED' AND c.approved_revision=c.current_revision
              AND b.deleted_at IS NULL AND b.status='ACTIVE' AND b.business_type='DEVELOPER_ADVERTISER'
              AND b.business_name IS NOT NULL
            """;
    private final JdbcTemplate jdbc;private final ObjectMapper mapper;private final CampaignPublicPhotos photos;private final Clock clock;private final PresaleBillingGuard billing;
    public CampaignPublicationReader(JdbcTemplate jdbc,ObjectMapper mapper,CampaignPublicPhotos photos,Clock clock,PresaleBillingGuard billing){this.jdbc=jdbc;this.mapper=mapper;this.photos=photos;this.clock=clock;this.billing=billing;}
    record Candidate(long id,long version,int revision,CampaignDetails details,String advertiser,long business) {}
    record PhotoTicket(long campaignId,long version,int revision,long photoRevision,CampaignPublicPhotos.Asset asset) {}
    public CampaignFeedResponse feed(CampaignFeedQuery query){
        Instant now=now();
        var scanned=query.beforeId()==null?jdbc.query(CANDIDATES+" ORDER BY c.id DESC LIMIT ?",this::candidate,query.pageSize()+1)
                :jdbc.query(CANDIDATES+" AND c.id<? ORDER BY c.id DESC LIMIT ?",this::candidate,query.beforeId(),query.pageSize()+1);
        boolean more=scanned.size()>query.pageSize();var page=more?scanned.subList(0,query.pageSize()):scanned;
        List<CampaignFeedItem> items=new ArrayList<>();
        for(var c:page){if(!ready(c,now))continue;var d=c.details();
            if(!d.placements().contains(query.placement())||d.longitude()<query.west()||d.longitude()>query.east()||d.latitude()<query.south()||d.latitude()>query.north())continue;
            if(photos.read(c.id())!=null)items.add(item(c));
        }
        // FE-021 승인 정책(2026-10-29). 운영 delivery gate의 기본 false는 별도로 유지한다.
        int maxCount=query.placement()==com.ssafy.ssabangpalbang.advertising.domain.CampaignPlacement.MAP?3:2;
        return new CampaignFeedResponse("LIVE",true,now,items,more?page.get(page.size()-1).id():null,more,new CampaignFeedResponse.Policy(maxCount,600000L,6));
    }
    public CampaignDetailResponse detail(long id){
        Instant now=now();var c=required(id,now);var manifest=photos.read(id);if(manifest==null)notFound();
        var d=c.details();var s=d.supply();var p=d.price();
        return new CampaignDetailResponse(now,item(c),new CampaignDetailResponse.Presale(id,d.siteName(),d.address(),
                new CampaignDetailResponse.Supply(s.totalUnits(),s.availableUnits(),s.asOf(),s.source()),
                new CampaignDetailResponse.Price(p.minWon().toPlainString(),p.maxWon().toPlainString(),p.basis(),p.asOf(),p.source()),d.landingUrl(),true),
                manifest.revision(),manifest.cover(),manifest.assets().stream().map(a->a.publicView(id)).toList());
    }
    public PhotoTicket photo(long id,UUID assetId){
        var c=required(id,now());var manifest=photos.read(id);if(manifest==null)notFound();
        var asset=manifest.assets().stream().filter(a->a.id().equals(assetId)).findFirst().orElseThrow(()->new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND));
        return new PhotoTicket(id,c.version(),c.revision(),manifest.revision(),asset);
    }
    private Candidate required(long id,Instant now){
        var candidates=jdbc.query(CANDIDATES+" AND c.id=?",this::candidate,id);
        if(candidates.isEmpty()||!ready(candidates.get(0),now))notFound();return candidates.get(0);
    }
    private Candidate candidate(ResultSet rs,int n)throws SQLException{
        CampaignDetails d;
        try{d=mapper.readValue(rs.getString(4),CampaignDetails.class);}catch(Exception e){d=null;}
        return new Candidate(rs.getLong(1),rs.getLong(2),rs.getInt(3),d,rs.getString(5),rs.getLong(6));
    }
    private boolean ready(Candidate c,Instant now){
        if(c.details()==null||c.advertiser().isBlank())return false;
        try{CampaignValidation.validateSubmission(c.details(),now);return !now.isBefore(c.details().startsAt())
            &&PresaleBillingGuard.publishable(billing.publicationStatus(c.business(),c.id(),c.details(),now));}
        catch(BusinessException e){return false;}
    }
    private CampaignFeedItem item(Candidate c){var d=c.details();return new CampaignFeedItem(c.id(),c.revision(),"presale-"+c.id(),"PRESALE",d.type(),c.advertiser(),
            d.title(),d.description(),"분양 정보 보기","APPROVED",true,d.startsAt(),d.endsAt(),
            d.placements().stream().map(p->p.name().toLowerCase(Locale.ROOT)).sorted().toList(),List.of(d.regionCode()),new CampaignFeedItem.Location(d.longitude(),d.latitude()));}
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static void notFound(){throw new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND);}
}
