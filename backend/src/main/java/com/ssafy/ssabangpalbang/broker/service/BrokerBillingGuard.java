package com.ssafy.ssabangpalbang.broker.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.billing.BillingTerms;
import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.*;

/** Financial source guard, not permission to publish or collect real money.
 * BillingService and BrokerOfficeService both lock business before reading/changing the office.
 * Use JDBC in that same transaction, not a potentially stale JPA managed office.
 */
@Component @RequiredArgsConstructor
public class BrokerBillingGuard {
    private static final Set<String> SEOUL=Set.of("11","11110","11140","11170","11200","11215","11230","11260","11290","11305","11320","11350","11380","11410","11440","11470","11500","11530","11545","11560","11590","11620","11650","11680","11710","11740");
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public record Snapshot(long id,long version,String status,boolean deleted,Instant validUntil,boolean collectible,List<String> blockers) {
        public Snapshot {blockers=List.copyOf(blockers);}
    }
    public void requireTerms(long business,BillingTerms terms) {
        if(!collectible(business,terms,clock.instant()))throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);
    }
    public boolean collectible(long business,BillingTerms terms,Instant at) {
        if(!"BROKER".equals(terms.kind()))return true;
        var snapshot=snapshot(business,terms.resourceId(),at);
        return snapshot!=null&&snapshot.collectible();
    }
    public Snapshot snapshot(long business,long office,Instant at) {
        var rows=jdbc.query("""
            SELECT o.id,o.row_version,o.status,o.deleted_at,o.confirmed_business_version,
              o.verification::text,o.details::text,b.status business_status,b.deleted_at business_deleted,
              b.row_version business_version,b.business_type,b.business_name
            FROM broker_office o JOIN business_account b ON b.id=o.business_id
            WHERE o.business_id=? AND o.id=?
            """,(rs,n)->{
                var blockers=new ArrayList<String>();
                var review=parse(rs.getString("verification"),BrokerRequests.Review.class);
                var details=parse(rs.getString("details"),BrokerDetails.class);
                boolean deleted=rs.getTimestamp("deleted_at")!=null;
                if(deleted)blockers.add("OFFICE_DELETED");
                if(!"VERIFIED".equals(rs.getString("status"))||review==null)blockers.add("OFFICE_NOT_VERIFIED");
                if(!"REAL_ESTATE_BROKER".equals(rs.getString("business_type"))||!"ACTIVE".equals(rs.getString("business_status"))
                        ||rs.getTimestamp("business_deleted")!=null||rs.getString("business_name")==null)blockers.add("BUSINESS_INELIGIBLE");
                long version=rs.getLong("business_version");Long confirmed=rs.getObject("confirmed_business_version",Long.class);
                if(review!=null) {
                    if(!Objects.equals(confirmed,version)||!Objects.equals(review.businessVersion(),version))blockers.add("BUSINESS_CHANGED");
                    if(review.decision()!=BrokerRequests.Decision.CONFIRM||review.checks()==null||!review.checks().allPassed()
                            ||review.checkedAt()==null||review.checkedAt().isAfter(at))blockers.add("VERIFICATION_INVALID");
                    if(review.validUntil()!=null&&!at.isBefore(review.validUntil()))blockers.add("VERIFICATION_EXPIRED");
                }
                if(details==null||details.serviceRegionCodes()==null||details.serviceRegionCodes().isEmpty()
                        ||details.serviceRegionCodes().stream().anyMatch(s->s==null||!SEOUL.contains(s)))blockers.add("REGION_INVALID");
                return new Snapshot(rs.getLong("id"),rs.getLong("row_version"),rs.getString("status"),deleted,
                    review==null?null:review.validUntil(),blockers.isEmpty(),blockers);
            },business,office);
        return rows.isEmpty()?null:rows.get(0);
    }
    private <T> T parse(String json,Class<T> type) {
        // Hibernate may store Instant as epoch seconds; the configured mapper handles both forms.
        try {return json==null?null:mapper.readValue(json,type);}
        catch(JsonProcessingException e){return null;}
    }
}
