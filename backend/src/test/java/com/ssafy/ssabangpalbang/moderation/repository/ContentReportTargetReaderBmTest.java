package com.ssafy.ssabangpalbang.moderation.repository;

import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignDetailResponse;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignFeedItem;
import com.ssafy.ssabangpalbang.advertising.service.CampaignAppService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.listing.dto.PublicListingDetail;
import com.ssafy.ssabangpalbang.listing.dto.PublicListingItem;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.partner.dto.PartnerContent;
import com.ssafy.ssabangpalbang.partner.dto.PartnerProfileResponse;
import com.ssafy.ssabangpalbang.partner.repository.PartnerProfileRepository;
import com.ssafy.ssabangpalbang.partner.repository.PartnerReadinessRow;
import com.ssafy.ssabangpalbang.partner.service.PartnerReadinessService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** BE-043: BM 광고 신고는 앱 공개 조회를 통과한 것만 받고, 피신고자 없이 신고 당시 내용을 남긴다. */
class ContentReportTargetReaderBmTest {

    private final CampaignAppService campaigns = mock(CampaignAppService.class);
    private final ListingAppService listings = mock(ListingAppService.class);
    private final PartnerReadinessService partners = mock(PartnerReadinessService.class);
    private final PartnerProfileRepository partnerProfiles = mock(PartnerProfileRepository.class);
    private final ContentReportTargetReader reader =
            new ContentReportTargetReader(null, null, campaigns, listings, partners, partnerProfiles);

    @Test
    void 앱에_보이는_분양_광고는_소재_버전과_함께_남기고_안_보이면_없는_것과_같다() {
        CampaignFeedItem ad = mock(CampaignFeedItem.class);
        when(ad.advertiserName()).thenReturn("예시 분양사");
        when(ad.title()).thenReturn("서울의 새집");
        when(ad.revision()).thenReturn(3);
        when(ad.description()).thenReturn("즉시 입주");
        CampaignDetailResponse detail = mock(CampaignDetailResponse.class);
        when(detail.advertisement()).thenReturn(ad);
        when(campaigns.detail(11L)).thenReturn(detail);
        when(campaigns.detail(12L)).thenThrow(new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND));

        assertThat(read(ContentReportTargetType.PRESALE_CAMPAIGN, 11L)).hasValueSatisfying(target -> {
            assertThat(target.ownerId()).isNull();
            assertThat(target.snapshot()).isEqualTo("예시 분양사 · 서울의 새집 (소재 3)\n\n즉시 입주");
        });
        assertThat(read(ContentReportTargetType.PRESALE_CAMPAIGN, 12L)).isEmpty();
    }

    @Test
    void 앱에_보이는_매물만_신고할_수_있다() {
        PublicListingItem item = mock(PublicListingItem.class);
        when(item.officeName()).thenReturn("가상 사무소");
        when(item.title()).thenReturn("가상 매물");
        when(item.revision()).thenReturn(2L);
        when(item.apartmentName()).thenReturn("가상 단지");
        PublicListingDetail detail = mock(PublicListingDetail.class);
        when(detail.item()).thenReturn(item);
        when(listings.detail(21L)).thenReturn(detail);
        when(listings.detail(22L)).thenThrow(new BusinessException(ErrorCode.LISTING_NOT_FOUND));

        assertThat(read(ContentReportTargetType.PROPERTY_LISTING, 21L)).hasValueSatisfying(target -> {
            assertThat(target.ownerId()).isNull();
            assertThat(target.snapshot()).isEqualTo("가상 사무소 · 가상 매물 (매물 2)\n\n가상 단지");
        });
        assertThat(read(ContentReportTargetType.PROPERTY_LISTING, 22L)).isEmpty();
    }

    @Test
    void 제휴_업체는_문의와_같은_적격_판정을_통과해야_한다() {
        when(partners.assess(31L)).thenReturn(new PartnerProfileResponse.Readiness(true, List.of()));
        when(partners.assess(32L)).thenReturn(new PartnerProfileResponse.Readiness(false, List.of("BUSINESS_INELIGIBLE")));
        PartnerContent content = mock(PartnerContent.class);
        when(content.displayName()).thenReturn("빠른이사");
        when(content.introduction()).thenReturn(null);
        PartnerReadinessRow row = mock(PartnerReadinessRow.class);
        when(row.getBusinessName()).thenReturn("빠른이사 주식회사");
        when(row.getContent()).thenReturn(content);
        when(partnerProfiles.findReadiness(31L)).thenReturn(Optional.of(row));

        assertThat(read(ContentReportTargetType.PARTNER_PROFILE, 31L))
                .hasValueSatisfying(target -> assertThat(target.snapshot()).isEqualTo("빠른이사 주식회사 · 빠른이사"));
        assertThat(read(ContentReportTargetType.PARTNER_PROFILE, 32L)).isEmpty();
        verifyNoInteractions(campaigns, listings);
    }

    private Optional<ContentReportTargetReader.Target> read(ContentReportTargetType type, Long id) {
        return reader.read(type, id, "", 99L);
    }
}
