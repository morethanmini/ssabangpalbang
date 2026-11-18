package com.ssafy.ssabangpalbang.inquiry.workflow;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.advertising.service.CampaignAppService;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.partner.service.PartnerReadinessService;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class CurrentInquiryRecipientAccess implements InquiryRecipientAccess {
    private final JdbcTemplate jdbc;
    private final CampaignAppService campaigns;
    private final ListingAppService listings;
    private final PartnerReadinessService partners;
    public void requireEligible(InquiryKind kind,long resource,long business,String desiredDistrict) {
        String sql;
        switch(kind){
            case PRESALE -> {campaigns.detail(resource);sql="SELECT business_id FROM presale_campaign WHERE id=?";}
            case BROKER_LISTING -> {listings.detail(resource);sql="SELECT o.business_id FROM property_listing l JOIN broker_office o ON o.id=l.office_id WHERE l.id=?";}
            case MOVING,INTERIOR -> {
                if(!partners.assess(resource).candidateEligible())deny();
                sql="SELECT business_id FROM partner_profile WHERE id=? AND service_type='"+(kind==InquiryKind.MOVING?"MOVING_PARTNER":"INTERIOR_PARTNER")+"'";
            }
            default -> throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        var ids=jdbc.query(sql,(rs,n)->rs.getLong(1),resource);
        if(ids.isEmpty()||ids.get(0)!=business)deny();
        if((kind==InquiryKind.MOVING||kind==InquiryKind.INTERIOR)&&desiredDistrict!=null
                &&!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM partner_profile_region WHERE partner_id=? AND region_code IN ('11',?))",
                    Boolean.class,resource,desiredDistrict)))deny();
    }
    private static void deny(){throw new BusinessException(ErrorCode.INQUIRY_RECIPIENT_UNAVAILABLE);}
}
