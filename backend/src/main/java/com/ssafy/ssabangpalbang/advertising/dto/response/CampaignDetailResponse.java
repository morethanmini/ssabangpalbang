package com.ssafy.ssabangpalbang.advertising.dto.response;

import java.time.*;
import java.util.*;

/** Public allow-list, deliberately not CampaignDetails or a persistence entity. */
public record CampaignDetailResponse(Instant asOf,CampaignFeedItem advertisement,Presale presale,long photoRevision,
                                     UUID representativePhotoId,List<Photo> photos) {
    public CampaignDetailResponse { photos=List.copyOf(photos); }
    public record Presale(long campaignId,String siteName,String address,Supply supply,Price price,String officialUrl,boolean officialLinkReviewed) {}
    public record Supply(Integer totalUnits,Integer availableUnits,LocalDate asOf,String source) {}
    public record Price(String minWon,String maxWon,String basis,LocalDate asOf,String source) {}
    public record Photo(UUID id,String contentPath,String contentType,int width,int height) {}
}
