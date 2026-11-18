package com.ssafy.ssabangpalbang.bmphoto.domain;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

public enum BmPhotoTarget {
    PRESALE_CAMPAIGN("presale-campaigns"), PARTNER("partners"), LISTING("listings");
    private final String resource;
    BmPhotoTarget(String resource) { this.resource=resource; }
    public String resource() { return resource; }
    public static BmPhotoTarget fromResource(String value) {
        for(var type:values()) if(type.resource.equals(value)) return type;
        throw new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND);
    }
}
