package com.ssafy.ssabangpalbang.partner.dto;

import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.global.error.*;

/** Selected apartment context only; no device location, user history or delivery override. */
public record PartnerFeedQuery(Long apartmentId, BusinessType serviceType, Long beforeId, Integer size) {
    public void validate() {
        if(apartmentId==null||apartmentId<=0||beforeId!=null&&beforeId<=0||pageSize()<1||pageSize()>100
                ||serviceType!=null&&serviceType!=BusinessType.MOVING_PARTNER&&serviceType!=BusinessType.INTERIOR_PARTNER)
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }
    public int pageSize(){return size==null?20:size;}
}
