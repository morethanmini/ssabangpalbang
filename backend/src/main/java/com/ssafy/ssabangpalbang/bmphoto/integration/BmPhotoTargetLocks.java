package com.ssafy.ssabangpalbang.bmphoto.integration;

import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.Map;

/** Scalar reads/locks avoid a JPA snapshot loaded before waiting on a business lock. */
@Component
public class BmPhotoTargetLocks {
    private final JdbcTemplate jdbc;
    public BmPhotoTargetLocks(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public TargetStamp lock(TargetRef ref,Long expected,boolean editable){
        String table=switch(ref.type()){case PRESALE_CAMPAIGN->"presale_campaign";case PARTNER->"partner_profile";case LISTING->"property_listing";};
        Long office=null;Long business;
        if(ref.type()==com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget.LISTING){
            office=scalar("SELECT office_id FROM property_listing WHERE id=?",ref.id());business=scalar("SELECT business_id FROM broker_office WHERE id=?",office);
        }else business=scalar("SELECT business_id FROM "+table+" WHERE id=?",ref.id());
        scalar("SELECT id FROM business_account WHERE id=? AND deleted_at IS NULL FOR UPDATE",business);
        if(office!=null)scalar("SELECT id FROM broker_office WHERE id=? AND deleted_at IS NULL FOR UPDATE",office);
        var result=jdbc.queryForList("SELECT row_version,"+(ref.type()==com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget.PRESALE_CAMPAIGN?"current_revision":"details_revision")+" AS revision,status,deleted_at FROM "+table+" WHERE id=? FOR UPDATE",ref.id());
        if(result.isEmpty())notFound();Map<String,Object> row=result.get(0);if(row.get("deleted_at")!=null)notFound();
        long version=((Number)row.get("row_version")).longValue(),revision=((Number)row.get("revision")).longValue();
        if(expected!=null&&(expected<0||expected!=version)||editable&&java.util.Set.of("SUSPENDED","EXPIRED").contains(row.get("status")))throw new BusinessException(ErrorCode.BM_PHOTO_CONFLICT);
        return new TargetStamp(version,revision);
    }
    private Long scalar(String sql,Object id){var result=jdbc.queryForList(sql,Long.class,id);if(result.isEmpty())notFound();return result.get(0);}
    private static void notFound(){throw new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND);}
}
