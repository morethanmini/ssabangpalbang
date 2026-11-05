package com.ssafy.ssabangpalbang.advertising.dto.response;
import java.util.List;
public record CampaignAuditListResponse(List<CampaignAuditResponse> items,int page,int size,long totalElements,boolean hasNext) {}
