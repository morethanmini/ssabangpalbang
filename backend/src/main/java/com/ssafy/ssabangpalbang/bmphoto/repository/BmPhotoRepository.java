package com.ssafy.ssabangpalbang.bmphoto.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoStorage.PreparedUpload;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** Feature-local JDBC persistence; every mutation is enclosed by BmPhotoTransactions. */
@Repository("bmPhotoRepository")
public class BmPhotoRepository {
    private final JdbcTemplate jdbc;private final ObjectMapper mapper;
    public BmPhotoRepository(JdbcTemplate jdbc,ObjectMapper mapper){this.jdbc=jdbc;this.mapper=mapper;}
    public record CollectionRow(UUID id,long revision,boolean managed) {}
    public record Operation(UUID id,String fingerprint,UUID assetId,String state,String result) {}
    public record Asset(UUID id,UUID collectionId,long uploader,String state,String originalName,String type,long size,
            String uploadKey,String originalKey,String safeKey,String safeType,Long safeSize,String sha256,Integer width,Integer height,
            UUID token,Instant leaseUntil,Instant expiresAt,String uploadUrl,Map<String,String> headers,Instant uploadUrlExpiresAt,Instant rawDeletedAt,Instant safeDeletedAt) {
        @Override public String toString(){return "BmPhotoAsset[id="+id+",state="+state+"]";}
    }
    public record Intent(UUID id,UUID assetId,String uploadKey,String finalKey,String type,long size,Instant tempDeletedAt,Instant finalDeletedAt) {}
    private String column(TargetRef target){return switch(target.type()){case PRESALE_CAMPAIGN->"campaign_id";case PARTNER->"partner_id";case LISTING->"listing_id";};}
    public CollectionRow collection(TargetRef target,boolean create,Instant now) {
        var values=jdbc.query("SELECT id,COALESCE(current_revision,0) AS revision,managed FROM bm_photo_collection WHERE "+column(target)+"=? FOR UPDATE",(rs,n)->new CollectionRow(rs.getObject("id",UUID.class),rs.getLong("revision"),rs.getBoolean("managed")),target.id());
        if(!values.isEmpty())return values.get(0);if(!create)return null;
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO bm_photo_collection(id,"+column(target)+",created_at) VALUES(?,?,?)",id,target.id(),ts(now));return new CollectionRow(id,0,false);
    }
    public void lockCollection(UUID id){jdbc.queryForObject("SELECT id FROM bm_photo_collection WHERE id=? FOR UPDATE",UUID.class,id);}
    public Operation operation(UUID collection,long actor,String kind,UUID request){
        return jdbc.query("SELECT id,fingerprint,asset_id,state,result::text FROM bm_photo_operation WHERE collection_id=? AND actor_admin_id=? AND kind=? AND client_request_id=?",
            (r,n)->new Operation(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class),r.getString(4),r.getString(5)),collection,actor,kind,request).stream().findFirst().orElse(null);
    }
    public UUID newOperation(UUID collection,long actor,String kind,UUID request,String fingerprint,UUID asset,Instant now){
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO bm_photo_operation(id,collection_id,actor_admin_id,kind,client_request_id,fingerprint,state,asset_id,created_at) VALUES(?,?,?,?,?,?,'PENDING',?,?)",id,collection,actor,kind,request,fingerprint,asset,ts(now));return id;
    }
    public void finishOperation(UUID id,Object result){jdbc.update("UPDATE bm_photo_operation SET state='COMPLETE',result=?::jsonb WHERE id=?",json(result),id);}
    public UUID newAsset(UUID collection,long actor,Prepare request,Instant now){
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO bm_photo_asset(id,collection_id,uploader_admin_id,state,original_name,content_type,size_bytes,created_at,expires_at) VALUES(?,?,?,'PENDING',?,?,?,?,?)",
            id,collection,actor,request.originalName(),request.contentType(),request.sizeBytes(),ts(now),ts(now.plusSeconds(86400)));return id;
    }
    public Asset asset(UUID id,boolean lock){return jdbc.query("SELECT * FROM bm_photo_asset WHERE id=?"+(lock?" FOR UPDATE":""),this::assetRow,id).stream().findFirst().orElseThrow(()->new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND));}
    private Asset assetRow(ResultSet r,int n)throws SQLException{
        return new Asset(r.getObject("id",UUID.class),r.getObject("collection_id",UUID.class),r.getLong("uploader_admin_id"),r.getString("state"),r.getString("original_name"),r.getString("content_type"),r.getLong("size_bytes"),
            r.getString("upload_key"),r.getString("original_key"),r.getString("safe_key"),r.getString("safe_content_type"),r.getObject("safe_size_bytes",Long.class),r.getString("sha256"),r.getObject("width",Integer.class),r.getObject("height",Integer.class),
            r.getObject("verification_token",UUID.class),time(r,"lease_until"),time(r,"expires_at"),r.getString("prepared_upload_url"),headers(r.getString("prepared_headers")),time(r,"upload_url_expires_at"),time(r,"raw_deleted_at"),time(r,"safe_deleted_at"));
    }
    public void prepared(UUID id,PreparedUpload upload){jdbc.update("UPDATE bm_photo_asset SET upload_key=?,prepared_upload_url=?,prepared_headers=?::jsonb,upload_url_expires_at=? WHERE id=? AND state='PENDING'",upload.uploadKey(),upload.uploadUrl(),json(upload.requiredHeaders()),ts(upload.expiresAt()),id);}
    public void verifying(UUID id,UUID token,Instant now){jdbc.update("UPDATE bm_photo_asset SET state='VERIFYING',verification_token=?,lease_until=?,updated_at=? WHERE id=?",token,ts(now.plusSeconds(180)),ts(now),id);}
    public void original(UUID id,UUID token,String key){if(jdbc.update("UPDATE bm_photo_asset SET original_key=? WHERE id=? AND state='VERIFYING' AND verification_token=?",key,id,token)!=1)conflict();}
    public void release(UUID id,UUID token,boolean invalid,Instant now){jdbc.update("UPDATE bm_photo_asset SET state=?,verification_token=NULL,lease_until=NULL,updated_at=? WHERE id=? AND state='VERIFYING' AND verification_token=?",invalid?"FAILED":"PENDING",ts(now),id,token);}
    public void ready(UUID id,UUID token,String key,String type,long size,String sha,int width,int height,Instant now){
        if(jdbc.update("UPDATE bm_photo_asset SET state='READY',safe_key=?,safe_content_type=?,safe_size_bytes=?,sha256=?,width=?,height=?,verification_token=NULL,lease_until=NULL,prepared_upload_url=NULL,prepared_headers=NULL,updated_at=? WHERE id=? AND state='VERIFYING' AND verification_token=?",key,type,size,sha,width,height,ts(now),id,token)!=1)conflict();
    }
    public void cancel(UUID id,Instant now){jdbc.update("UPDATE bm_photo_asset SET state='CANCELLED',verification_token=NULL,lease_until=NULL,prepared_upload_url=NULL,prepared_headers=NULL,updated_at=? WHERE id=?",ts(now),id);}
    public boolean referenced(UUID id){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM bm_photo_revision_item WHERE asset_id=?)",Boolean.class,id));}
    public List<PhotoItem> items(UUID collection,long revision){return jdbc.query("SELECT asset_id,rights_evidence FROM bm_photo_revision_item WHERE collection_id=? AND revision=? ORDER BY position",(r,n)->new PhotoItem(r.getObject(1,UUID.class),r.getString(2)),collection,revision);}
    public UUID representative(UUID collection,long revision){return revision==0?null:jdbc.queryForObject("SELECT representative_asset_id FROM bm_photo_revision WHERE collection_id=? AND revision=?",UUID.class,collection,revision);}
    public void appendRevision(UUID collection,long revision,UUID representative,long actor,TargetStamp stamp,String reason,List<PhotoItem> items,Instant now){
        jdbc.update("INSERT INTO bm_photo_revision(collection_id,revision,representative_asset_id,actor_admin_id,target_version,details_revision,reason,created_at) VALUES(?,?,?,?,?,?,?,?)",collection,revision,representative,actor,stamp.version(),stamp.detailsRevision(),reason,ts(now));
        for(int i=0;i<items.size();i++){var item=items.get(i);jdbc.update("INSERT INTO bm_photo_revision_item(collection_id,revision,position,asset_id,rights_evidence) VALUES(?,?,?,?,?)",collection,revision,i,item.assetId(),item.rightsEvidence());}
        jdbc.update("UPDATE bm_photo_collection SET current_revision=?,managed=TRUE,row_version=row_version+1 WHERE id=?",revision,collection);
    }
    public void reserveIntent(UUID asset,PreparedUpload upload,String type,long size,Instant now){jdbc.update("INSERT INTO bm_photo_cleanup_intent(id,asset_id,upload_key,content_type,size_bytes,created_at,expires_at) VALUES(?,?,?,?,?,?,?)",UUID.randomUUID(),asset,upload.uploadKey(),type,size,ts(now),ts(now.plusSeconds(86400)));}
    public void resolveIntent(String uploadKey,String finalKey){jdbc.update("UPDATE bm_photo_cleanup_intent SET final_key=? WHERE upload_key=? AND (final_key IS NULL OR final_key=?)",finalKey,uploadKey,finalKey);}
    public List<Intent> intents(UUID asset){return jdbc.query("SELECT * FROM bm_photo_cleanup_intent WHERE asset_id=?",(r,n)->new Intent(r.getObject("id",UUID.class),r.getObject("asset_id",UUID.class),r.getString("upload_key"),r.getString("final_key"),r.getString("content_type"),r.getLong("size_bytes"),time(r,"temp_deleted_at"),time(r,"final_deleted_at")),asset);}
    public List<UUID> cleanupCandidates(Instant now,int limit){return jdbc.query("SELECT a.id FROM bm_photo_asset a WHERE a.expires_at<=? AND (a.raw_deleted_at IS NULL OR a.safe_deleted_at IS NULL AND NOT EXISTS(SELECT 1 FROM bm_photo_revision_item i WHERE i.asset_id=a.id) OR EXISTS(SELECT 1 FROM bm_photo_cleanup_intent c WHERE c.asset_id=a.id AND (c.temp_deleted_at IS NULL OR c.final_deleted_at IS NULL AND (c.final_key IS DISTINCT FROM a.safe_key OR NOT EXISTS(SELECT 1 FROM bm_photo_revision_item i WHERE i.asset_id=a.id))))) ORDER BY a.expires_at,a.id LIMIT ?",(r,n)->r.getObject(1,UUID.class),ts(now),limit);}
    public void expire(UUID id,Instant now){jdbc.update("UPDATE bm_photo_asset SET state='EXPIRED',verification_token=NULL,lease_until=NULL,prepared_upload_url=NULL,prepared_headers=NULL,updated_at=? WHERE id=?",ts(now),id);}
    public void rawDeleted(UUID id,Instant now){jdbc.update("UPDATE bm_photo_asset SET raw_deleted_at=? WHERE id=?",ts(now),id);}
    public void safeDeleted(UUID id,Instant now){jdbc.update("UPDATE bm_photo_asset SET safe_deleted_at=? WHERE id=?",ts(now),id);}
    public void intentTempDeleted(UUID id,Instant now){jdbc.update("UPDATE bm_photo_cleanup_intent SET temp_deleted_at=? WHERE id=?",ts(now),id);}
    public void intentFinalDeleted(UUID id,Instant now){jdbc.update("UPDATE bm_photo_cleanup_intent SET final_deleted_at=? WHERE id=?",ts(now),id);}
    public String json(Object object){try{return mapper.writeValueAsString(object);}catch(Exception e){throw new IllegalStateException("BM photo JSON conversion failed");}}
    private Map<String,String> headers(String value){try{return value==null?Map.of():mapper.readValue(value,new TypeReference<Map<String,String>>(){});}catch(Exception e){throw new IllegalStateException("BM photo headers invalid");}}
    private static Instant time(ResultSet r,String column)throws SQLException {Timestamp value=r.getTimestamp(column);return value==null?null:value.toInstant();}
    private static Timestamp ts(Instant value){return value==null?null:Timestamp.from(value);}
    private static void conflict(){throw new BusinessException(ErrorCode.BM_PHOTO_CONFLICT);}
}
