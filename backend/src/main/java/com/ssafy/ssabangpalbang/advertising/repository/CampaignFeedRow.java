package com.ssafy.ssabangpalbang.advertising.repository;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignRevision;
import com.ssafy.ssabangpalbang.advertising.domain.PresaleCampaign;
import com.ssafy.ssabangpalbang.business.domain.BusinessPartner;

/** Joined snapshot for internal mapping, never an HTTP response. */
public record CampaignFeedRow(PresaleCampaign campaign, CampaignRevision revision, BusinessPartner business) {}
