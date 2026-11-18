package com.ssafy.ssabangpalbang.listing.dto;
import java.time.Instant;
public record ListingApproval(Long businessVersion,Long officeVersion,Long detailsRevision,ApartmentIdentity apartment,Instant approvedAt) {}
