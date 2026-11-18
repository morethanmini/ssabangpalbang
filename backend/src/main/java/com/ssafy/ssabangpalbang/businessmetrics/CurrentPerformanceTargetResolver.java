package com.ssafy.ssabangpalbang.businessmetrics;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryRecipientAccess;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor
public class CurrentPerformanceTargetResolver implements PerformanceTargetResolver {
    private final JdbcTemplate jdbc;
    private final InquiryRecipientAccess recipients;
    public long lockEligible(InquiryKind kind,long resource,String placement) {
        String query=switch(kind){
            case PRESALE -> "SELECT business_id FROM presale_campaign WHERE id=?";
            case MOVING,INTERIOR -> "SELECT business_id FROM partner_profile WHERE id=?";
            case BROKER_LISTING -> "SELECT o.business_id FROM property_listing l JOIN broker_office o ON o.id=l.office_id WHERE l.id=?";
        };
        var ids=jdbc.query(query,(rs,n)->rs.getLong(1),resource);
        if(ids.isEmpty())deny();long business=ids.get(0);
        if(jdbc.query("SELECT id FROM business_account WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL FOR UPDATE",(rs,n)->rs.getLong(1),business).isEmpty())deny();
        recipients.requireEligible(kind,resource,business);
        if(kind==InquiryKind.PRESALE&&!"DETAIL".equals(placement)){
            Boolean allowed=jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM presale_campaign c JOIN presale_campaign_revision r ON r.campaign_id=c.id
                  AND r.revision=c.current_revision WHERE c.id=? AND (r.details->'placements') @> CAST(? AS jsonb))
                """,Boolean.class,resource,"[\""+placement+"\"]");
            if(!Boolean.TRUE.equals(allowed))deny();
        }
        return business;
    }
    private static void deny(){throw new BusinessException(ErrorCode.INQUIRY_RECIPIENT_UNAVAILABLE);}
}
