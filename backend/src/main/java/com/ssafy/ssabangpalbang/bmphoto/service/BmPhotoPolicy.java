package com.ssafy.ssabangpalbang.bmphoto.service;

import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.PhotoItem;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import java.util.*;

public final class BmPhotoPolicy {
    public static final int MAX_PHOTOS=20;
    public static final long MAX_BYTES=10L*1024*1024;
    public static final long MAX_PIXELS=24_000_000L;
    private BmPhotoPolicy() {}
    public static void validateUpload(String type,long bytes) {
        if(!"image/jpeg".equals(type)&&!"image/png".equals(type))fail(ErrorCode.BM_PHOTO_UNSUPPORTED);
        if(bytes<1)invalid();
        if(bytes>MAX_BYTES)fail(ErrorCode.BM_PHOTO_TOO_LARGE);
    }
    public static void validateManifest(List<PhotoItem> items,UUID representative) {
        if(items==null||items.size()>MAX_PHOTOS)invalid();
        Set<UUID> seen=new HashSet<>();
        for(var item:items) {
            if(item==null||item.assetId()==null||!seen.add(item.assetId()))invalid();
            if(item.rightsEvidence()!=null)text(item.rightsEvidence(),500,false);
        }
        if(items.isEmpty()?representative!=null:representative==null||!seen.contains(representative))invalid();
    }
    public static void validateReview(List<PhotoItem> items,boolean required) {
        if(items==null||required&&items.isEmpty())invalid();
        for(var item:items) { if(item==null)invalid();text(item.rightsEvidence(),500,true); }
    }
    public static void text(String value,int max,boolean required) {
        if(value==null) { if(required)invalid();return; }
        if(value.length()>max||required&&value.isBlank()||value.codePoints().anyMatch(c->c<32||c==127))invalid();
    }
    public static void invalid() { fail(ErrorCode.BM_PHOTO_INVALID); }
    public static void fail(ErrorCode code) { throw new BusinessException(code); }
}
