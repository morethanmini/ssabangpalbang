package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.listing.dto.*;
import org.springframework.stereotype.Service;

@Service
public class ListingAppService {
    private final ListingDeliveryProperties gate;
    private final ListingFeedService disabled;
    private final ListingPublicationReader reader;
    public ListingAppService(ListingDeliveryProperties gate,ListingFeedService disabled,ListingPublicationReader reader){this.gate=gate;this.disabled=disabled;this.reader=reader;}
    public ListingFeedResponse feed(ListingFeedQuery query){
        var base=disabled.disabled(query);if(!gate.enabled()||!"DETAIL".equals(base.context().placement()))return base;
        return reader.feed(query,base.context());
    }
    public PublicListingDetail detail(long id){
        if(id<=0)throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        if(!gate.enabled())throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);return reader.detail(id);
    }
}
