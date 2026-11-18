package com.ssafy.ssabangpalbang.listing.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PublicListingDetail(Instant asOf,PublicListingItem item,long photoRevision,UUID representativePhotoId,List<Photo> photos) {
    public PublicListingDetail { photos=List.copyOf(photos); }
    public record Photo(UUID id,String contentPath,String contentType,int width,int height) {}
}
