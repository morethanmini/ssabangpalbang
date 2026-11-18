package com.ssafy.ssabangpalbang.bmphoto.dto;

import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import java.util.List;
import java.util.UUID;

public final class BmPhotoRequests {
    private BmPhotoRequests() {}
    public record TargetRef(BmPhotoTarget type,long id) {}
    public record TargetStamp(long version,long detailsRevision) {}
    public record PhotoItem(UUID assetId,String rightsEvidence) {}
    public record Prepare(UUID clientRequestId,String originalName,String contentType,long sizeBytes) {}
    public record Complete(UUID clientRequestId) {}
    public record Replace(UUID clientRequestId,Long expectedTargetVersion,Long expectedPhotoRevision,
            List<PhotoItem> orderedItems,UUID representativeAssetId,String reason) {
        public Replace { if(orderedItems!=null)orderedItems=List.copyOf(orderedItems); }
    }
}
