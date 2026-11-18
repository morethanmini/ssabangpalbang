package com.ssafy.ssabangpalbang.advertising;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignPlacement;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignType;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.function.Consumer;

final class CampaignFixtures {
    static final Instant NOW = Instant.parse("2026-10-23T03:00:00Z");
    static final Instant START = Instant.parse("2026-11-01T01:00:00Z");
    static final Instant END = Instant.parse("2026-11-10T01:00:00Z");

    static CampaignDetails complete() { return details(ignored -> {}); }
    static CampaignDetails details(Consumer<Builder> change) {
        Builder builder = new Builder();
        change.accept(builder);
        return builder.build();
    }

    static final class Builder {
        CampaignType type = CampaignType.PRESALE;
        String siteName = "서울 테스트 분양 현장";
        String address = "서울특별시 강남구 테스트로 1";
        Double latitude = 37.5;
        Double longitude = 127.0;
        String regionCode = "11680";
        Set<CampaignPlacement> placements = Set.of(CampaignPlacement.MAP);
        String title = "분양 안내";
        String description = "공식 공고에서 공급 정보를 확인해 주세요.";
        String landingUrl = "https://example.com/presale";
        String publicContact = "02-1234-5678";
        CampaignDetails.Supply supply = new CampaignDetails.Supply(100, 10, LocalDate.of(2026,10,20), "supply-evidence-1");
        CampaignDetails.Price price = new CampaignDetails.Price(new BigDecimal("500000000"), new BigDecimal("700000000"),
                "84제곱미터 공급금액 범위", LocalDate.of(2026,10,20), "price-evidence-1");
        CampaignDetails.Material material = new CampaignDetails.Material("creative-1", "rights-evidence-1");
        CampaignDetails.Contract contract = new CampaignDetails.Contract("contract-1", "v1",
                Instant.parse("2026-10-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"));
        Instant startsAt = START;
        Instant endsAt = END;
        BigDecimal budgetWon;

        CampaignDetails build() {
            return new CampaignDetails(type,siteName,address,latitude,longitude,regionCode,placements,title,description,
                    landingUrl,publicContact,supply,price,material,contract,startsAt,endsAt,budgetWon);
        }
    }
}
