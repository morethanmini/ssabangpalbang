package com.ssafy.ssabangpalbang.advertising.dto.response;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignType;
import java.time.Instant;
import java.util.List;

/** Explicit allow-list. Never embed CampaignDetails, a business profile or an entity here. */
public record CampaignFeedItem(long campaignId, int revision, String id, String category, CampaignType campaignType,
        String advertiserName, String title, String description, String actionLabel, String status, boolean businessActive,
        Instant startsAt, Instant endsAt, List<String> placements, List<String> regionCodes, Location location) {
    public CampaignFeedItem { placements=List.copyOf(placements);regionCodes=List.copyOf(regionCodes); }
    public record Location(double longitude, double latitude) {}
}
