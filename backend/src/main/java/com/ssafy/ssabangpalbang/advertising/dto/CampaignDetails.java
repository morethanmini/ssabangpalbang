package com.ssafy.ssabangpalbang.advertising.dto;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignPlacement;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Immutable revision payload; contains explicit public contact, not the business's internal contact. */
public record CampaignDetails(CampaignType type, String siteName, String address, Double latitude, Double longitude,
        String regionCode, Set<CampaignPlacement> placements, String title, String description, String landingUrl,
        String publicContact, Supply supply, Price price, Material material, Contract contract,
        Instant startsAt, Instant endsAt, BigDecimal budgetWon) {
    public CampaignDetails {
        siteName=normalize(siteName); address=normalize(address); regionCode=normalize(regionCode);
        title=normalize(title); description=normalize(description); landingUrl=normalize(landingUrl);
        publicContact=normalize(publicContact);
        placements=placements==null ? Set.of() : Collections.unmodifiableSet(new HashSet<>(placements));
        budgetWon=number(budgetWon);
    }
    public record Supply(Integer totalUnits, Integer availableUnits, LocalDate asOf, String source) {
        public Supply { source=normalize(source); }
    }
    public record Price(BigDecimal minWon, BigDecimal maxWon, String basis, LocalDate asOf, String source) {
        public Price { minWon=number(minWon); maxWon=number(maxWon); basis=normalize(basis); source=normalize(source); }
    }
    public record Material(String reference, String rightsEvidence) {
        public Material { reference=normalize(reference); rightsEvidence=normalize(rightsEvidence); }
    }
    public record Contract(String reference, String version, Instant startsAt, Instant endsAt) {
        public Contract { reference=normalize(reference); version=normalize(version); }
    }
    private static String normalize(String value) { return value==null || value.isBlank() ? null : value.strip(); }
    private static BigDecimal number(BigDecimal value) { return value==null ? null : value.stripTrailingZeros(); }
}
