package com.ssafy.ssabangpalbang.advertising.dto.request;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignPlacement;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

/** Screen viewport only. No device location, history, personal profile or delivery override. */
public record CampaignFeedQuery(CampaignPlacement placement, Double west, Double south, Double east, Double north,
                                Long beforeId, Integer size) {
    public void validate() {
        if ((placement != CampaignPlacement.MAP && placement != CampaignPlacement.LIST)
                || !coordinate(west,180) || !coordinate(east,180) || !coordinate(south,90) || !coordinate(north,90)
                || west >= east || south >= north || beforeId != null && beforeId <= 0
                || pageSize() < 1 || pageSize() > 100) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }
    public int pageSize() { return size == null ? 20 : size; }
    private static boolean coordinate(Double value, int max) {
        return value != null && Double.isFinite(value) && value >= -max && value <= max;
    }
}
