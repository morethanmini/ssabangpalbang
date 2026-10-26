package com.ssafy.ssabangpalbang.listing.dto;
public record ListingSnapshot(Long officeId,String sourceReference,ListingDetails details,ApartmentIdentity apartment,
        ListingApproval approval,Long businessVersion,Long officeVersion) {}
