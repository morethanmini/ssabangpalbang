package com.ssafy.ssabangpalbang.advertising.service;

import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignDetailResponse.Photo;
import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;

/** Read-only current manifest. No administrator row locks, raw images, URLs or mutable fallback. */
@Component
public class CampaignPublicPhotos {
    private final JdbcTemplate jdbc;
    public CampaignPublicPhotos(JdbcTemplate jdbc){this.jdbc=jdbc;}
    record Asset(UUID id,String key,String type,long size,String sha256,int width,int height) {
        @Override public String toString(){return "CampaignPhoto["+id+"]";}
        Photo publicView(long campaignId){return new Photo(id,"/api/v1/advertising/presale-campaigns/"+campaignId+"/photos/"+id+"/content",type,width,height);}
    }
    record Manifest(long revision,UUID cover,List<Asset> assets) {
        Manifest { assets=List.copyOf(assets); }
        static Manifest legacy(){return new Manifest(0,null,List.of());}
    }
    private record Row(boolean managed,Long revision,UUID cover,Integer position,String rights,UUID assetId,
                       String state,String key,String type,Long size,String sha,Integer width,Integer height,boolean deleted) {}
    /** null means an opted-in manifest is invalid, not that legacy photos should be used. */
    Manifest read(long campaignId){
        var rows=jdbc.query("""
                SELECT c.managed,c.current_revision,r.representative_asset_id,i.position,i.rights_evidence,
                       a.id,a.state,a.safe_key,a.safe_content_type,a.safe_size_bytes,a.sha256,a.width,a.height,
                       a.safe_deleted_at IS NOT NULL AS deleted
                FROM bm_photo_collection c
                LEFT JOIN bm_photo_revision r ON r.collection_id=c.id AND r.revision=c.current_revision
                LEFT JOIN bm_photo_revision_item i ON i.collection_id=r.collection_id AND i.revision=r.revision
                LEFT JOIN bm_photo_asset a ON a.id=i.asset_id AND a.collection_id=c.id
                WHERE c.campaign_id=? ORDER BY i.position
                """,(r,n)->new Row(r.getBoolean(1),r.getObject(2,Long.class),r.getObject(3,UUID.class),r.getObject(4,Integer.class),
                r.getString(5),r.getObject(6,UUID.class),r.getString(7),r.getString(8),r.getString(9),r.getObject(10,Long.class),
                r.getString(11),r.getObject(12,Integer.class),r.getObject(13,Integer.class),r.getBoolean(14)),campaignId);
        if(rows.isEmpty()||!rows.get(0).managed())return Manifest.legacy();
        var head=rows.get(0);
        if(head.revision()==null||head.revision()<1||head.cover()==null||rows.size()>BmPhotoPolicy.MAX_PHOTOS)return null;
        List<Asset> assets=new ArrayList<>();Set<UUID> seen=new HashSet<>();
        for(var r:rows){
            if(r.position()==null||r.position()!=assets.size()||r.assetId()==null||!seen.add(r.assetId())||!"READY".equals(r.state())||r.deleted()
                    ||r.rights()==null||r.rights().isBlank()||r.rights().length()>500||r.rights().codePoints().anyMatch(c->c<32||c==127)
                    ||r.key()==null||!r.key().startsWith("bm-images/")||r.key().contains("..")||r.key().length()>500
                    ||r.key().codePoints().anyMatch(c->c<32||c==127)
                    ||!Set.of("image/png","image/jpeg").contains(Objects.toString(r.type(),""))
                    ||r.size()==null||r.size()<1||r.size()>BmPhotoPolicy.MAX_BYTES||r.sha()==null||!r.sha().matches("[0-9a-f]{64}")
                    ||r.width()==null||r.height()==null||r.width()<1||r.height()<1||(long)r.width()*r.height()>BmPhotoPolicy.MAX_PIXELS)return null;
            assets.add(new Asset(r.assetId(),r.key(),r.type(),r.size(),r.sha(),r.width(),r.height()));
        }
        return seen.contains(head.cover())?new Manifest(head.revision(),head.cover(),assets):null;
    }
}
