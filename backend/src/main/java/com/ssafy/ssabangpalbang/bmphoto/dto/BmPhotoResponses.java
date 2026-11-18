package com.ssafy.ssabangpalbang.bmphoto.dto;

import java.time.Instant;
import java.util.*;

public final class BmPhotoResponses {
    private BmPhotoResponses() {}
    public record UploadResponse(UUID assetId,String uploadUrl,String method,Map<String,String> requiredHeaders,Instant expiresAt) {
        public UploadResponse { requiredHeaders=Map.copyOf(requiredHeaders); }
        @Override public String toString(){return "UploadResponse[assetId="+assetId+", signed request redacted]";}
    }
    public record AssetResponse(UUID assetId,String state,String previewPath,String contentType,Long sizeBytes,Integer width,Integer height) {}
    public record DisplayContent(byte[] bytes,String contentType) {
        public DisplayContent {bytes=bytes.clone();} @Override public byte[] bytes(){return bytes.clone();}
    }
    public record PhotoResponse(UUID assetId,String previewPath,String contentType,Long sizeBytes,Integer width,Integer height,String rightsEvidence) {}
    public record PhotoSetResponse(long targetVersion,long detailsRevision,long photoRevision,UUID representativeAssetId,List<PhotoResponse> items) {
        public PhotoSetResponse {items=List.copyOf(items);}
    }
    public record CleanupResult(int processed,int failed) {}
}
