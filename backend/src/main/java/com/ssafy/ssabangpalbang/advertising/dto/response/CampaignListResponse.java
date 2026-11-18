package com.ssafy.ssabangpalbang.advertising.dto.response;
import java.util.List;
public record CampaignListResponse(List<CampaignResponse> items,int page,int size,long totalElements,boolean hasNext) {}
