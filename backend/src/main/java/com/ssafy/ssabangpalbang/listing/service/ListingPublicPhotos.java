package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import com.ssafy.ssabangpalbang.listing.dto.PublicListingDetail.Photo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;

/** Current display-only manifest; no upload/original object or signed URL fallback. */
@Component
public class ListingPublicPhotos {
    private final JdbcTemplate jdbc;
    public ListingPublicPhotos(JdbcTemplate jdbc){this.jdbc=jdbc;}
    record Asset(UUID id,String key,String type,long size,String sha256,int width,int height){
        @Override public String toString(){return "ListingPhoto["+id+"]";}
        Photo publicView(long listingId){return new Photo(id,"/api/v1/advertising/listings/"+listingId+"/photos/"+id+"/content",type,width,height);}
    }
    record Manifest(long revision,UUID cover,List<Asset> assets){
        Manifest{assets=List.copyOf(assets);}
        static Manifest legacy(){return new Manifest(0,null,List.of());}
    }
    private record Head(UUID id,boolean managed,Long revision){}
    private record Row(UUID cover,Integer position,String rights,UUID assetId,String state,String key,String type,
                       Long size,String sha,Integer width,Integer height,boolean deleted){}
    /** null fails closed for an invalid opted-in collection; legacy references never become URLs. */
    Manifest read(long listingId){
        var heads=jdbc.query("SELECT id,managed,current_revision FROM bm_photo_collection WHERE listing_id=?",
                (r,n)->new Head(r.getObject(1,UUID.class),r.getBoolean(2),r.getObject(3,Long.class)),listingId);
        if(heads.isEmpty()||!heads.get(0).managed())return Manifest.legacy();
        var head=heads.get(0);if(head.revision()==null||head.revision()<1)return null;
        var rows=jdbc.query("""
                SELECT r.representative_asset_id,i.position,i.rights_evidence,a.id,a.state,a.safe_key,a.safe_content_type,
                       a.safe_size_bytes,a.sha256,a.width,a.height,a.safe_deleted_at IS NOT NULL AS deleted
                FROM bm_photo_revision r
                LEFT JOIN bm_photo_revision_item i ON i.collection_id=r.collection_id AND i.revision=r.revision
                LEFT JOIN bm_photo_asset a ON a.id=i.asset_id AND a.collection_id=r.collection_id
                WHERE r.collection_id=? AND r.revision=? ORDER BY i.position
                """,(r,n)->new Row(r.getObject(1,UUID.class),r.getObject(2,Integer.class),r.getString(3),r.getObject(4,UUID.class),
                r.getString(5),r.getString(6),r.getString(7),r.getObject(8,Long.class),r.getString(9),r.getObject(10,Integer.class),r.getObject(11,Integer.class),r.getBoolean(12)),head.id(),head.revision());
        if(rows.isEmpty()||rows.size()>BmPhotoPolicy.MAX_PHOTOS||rows.get(0).cover()==null)return null;
        var assets=new ArrayList<Asset>();Set<UUID> seen=new HashSet<>();
        for(var r:rows){
            if(r.position()==null||r.position()!=assets.size()||r.assetId()==null||!seen.add(r.assetId())||!"READY".equals(r.state())||r.deleted()
                    ||r.rights()==null||r.rights().isBlank()||r.rights().length()>500||r.rights().codePoints().anyMatch(c->c<32||c==127)
                    ||r.key()==null||r.key().length()>500||!r.key().matches("bm-images/[A-Za-z0-9][A-Za-z0-9/_.-]*")||r.key().contains("..")
                    ||!Set.of("image/png","image/jpeg").contains(Objects.toString(r.type(),""))
                    ||r.size()==null||r.size()<1||r.size()>BmPhotoPolicy.MAX_BYTES||r.sha()==null||!r.sha().matches("[0-9a-f]{64}")
                    ||r.width()==null||r.height()==null||r.width()<1||r.height()<1||(long)r.width()*r.height()>BmPhotoPolicy.MAX_PIXELS)return null;
            assets.add(new Asset(r.assetId(),r.key(),r.type(),r.size(),r.sha(),r.width(),r.height()));
        }
        return seen.contains(rows.get(0).cover())?new Manifest(head.revision(),rows.get(0).cover(),assets):null;
    }
}
