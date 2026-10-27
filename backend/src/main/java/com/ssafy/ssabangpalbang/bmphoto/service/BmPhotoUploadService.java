package com.ssafy.ssabangpalbang.bmphoto.service;

import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoResponses.*;
import com.ssafy.ssabangpalbang.bmphoto.gateway.*;
import com.ssafy.ssabangpalbang.bmphoto.image.BmPhotoImageSanitizer;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository.Asset;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

@Service @Transactional(propagation=Propagation.NOT_SUPPORTED)
public class BmPhotoUploadService {
    private final BmPhotoTransactions tx;private final BmPhotoRepository rows;private final BmPhotoStorage storage;
    private final BmPhotoImageSanitizer sanitizer;private final Clock clock;private final BmPhotoGatewayProperties properties;
    public BmPhotoUploadService(BmPhotoTransactions tx,BmPhotoRepository rows,BmPhotoStorage storage,BmPhotoImageSanitizer sanitizer,Clock clock,BmPhotoGatewayProperties properties){
        this.tx=tx;this.rows=rows;this.storage=storage;this.sanitizer=sanitizer;this.clock=clock;this.properties=properties;
    }
    private record PreparedWork(Asset asset,UUID operation,long actor) {}
    public UploadResponse prepare(TargetRef target,Prepare request) {
        enabled();if(request==null||request.clientRequestId()==null)BmPhotoPolicy.invalid();
        BmPhotoPolicy.text(request.originalName(),255,true);BmPhotoPolicy.validateUpload(request.contentType(),request.sizeBytes());
        String fingerprint=hash(rows.json(request));
        PreparedWork work=tx.with(target,null,true,true,c->{
            var op=rows.operation(c.collection().id(),c.actor(),"PREPARE",request.clientRequestId());
            if(op!=null){if(!op.fingerprint().equals(fingerprint))conflict();return new PreparedWork(owned(c,op.assetId()),op.id(),c.actor());}
            UUID asset=rows.newAsset(c.collection().id(),c.actor(),request,clock.instant());
            UUID operation=rows.newOperation(c.collection().id(),c.actor(),"PREPARE",request.clientRequestId(),fingerprint,asset,clock.instant());
            return new PreparedWork(rows.asset(asset,true),operation,c.actor());
        });
        if(work.asset().uploadKey()!=null)return uploadResponse(work.asset());
        var prepared=storage.prepare(work.asset().type(),work.asset().size());
        if(prepared==null||prepared.expiresAt()==null||!prepared.expiresAt().isAfter(clock.instant())
                ||prepared.expiresAt().isAfter(work.asset().expiresAt()))throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        return tx.with(target,null,true,false,c->{Asset a=owned(c,work.asset().id());
            if(c.actor()!=work.actor()||!a.state().equals("PENDING")||!a.expiresAt().isAfter(clock.instant()))conflict();
            if(a.uploadKey()==null)rows.prepared(a.id(),prepared);
            rows.finishOperation(work.operation(),Map.of("assetId",a.id()));return uploadResponse(rows.asset(a.id(),false));});
    }
    private record Verification(Asset asset,UUID token,UUID operation,long actor) {}
    public AssetResponse complete(TargetRef target,UUID id,Complete request) {
        enabled();if(request==null||request.clientRequestId()==null)BmPhotoPolicy.invalid();
        Verification work=tx.with(target,null,true,false,c->{Asset a=owned(c,id);
            if(a.state().equals("READY"))return new Verification(a,null,null,c.actor());
            if(!a.expiresAt().isAfter(clock.instant())||Set.of("CANCELLED","EXPIRED","FAILED").contains(a.state()))conflict();
            if(a.uploadKey()==null||a.state().equals("VERIFYING")&&a.leaseUntil().isAfter(clock.instant()))conflict();
            String fp=hash(id.toString());var op=rows.operation(c.collection().id(),c.actor(),"COMPLETE",request.clientRequestId());
            if(op!=null&&!op.fingerprint().equals(fp))conflict();
            UUID operation=op==null?rows.newOperation(c.collection().id(),c.actor(),"COMPLETE",request.clientRequestId(),fp,id,clock.instant()):op.id();
            UUID token=UUID.randomUUID();rows.verifying(id,token,clock.instant());return new Verification(a,token,operation,c.actor());
        });
        if(work.token()==null)return response(target,work.asset());
        try {
            Asset a=work.asset();var original=a.originalKey()==null?storage.verify(a.uploadKey(),a.type(),a.size()):new BmPhotoStorage.VerifiedObject(a.originalKey(),a.type(),a.size(),"verified");
            tx.system(r->{r.original(id,work.token(),original.key());return null;});
            var image=sanitizer.sanitize(storage.read(original,BmPhotoPolicy.MAX_BYTES),a.type());
            AtomicReference<String> derivativeUpload=new AtomicReference<>();
            var display=storage.store(image,prepared->{
                tx.with(target,null,true,false,c->{Asset current=owned(c,id);requireLease(current,work.token());
                    rows.reserveIntent(id,prepared,image.contentType(),image.bytes().length,clock.instant());return null;});
                derivativeUpload.set(prepared.uploadKey());
            });
            tx.system(r->{r.resolveIntent(derivativeUpload.get(),display.key());return null;});
            return tx.with(target,null,true,false,c->{Asset current=owned(c,id);requireLease(current,work.token());
                if(c.actor()!=work.actor()||!current.expiresAt().isAfter(clock.instant()))conflict();
                rows.ready(id,work.token(),display.key(),display.contentType(),display.sizeBytes(),image.sha256(),image.width(),image.height(),clock.instant());
                var result=response(target,rows.asset(id,false));rows.finishOperation(work.operation(),result);return result;});
        } catch(BusinessException e) {
            boolean permanent=Set.of(ErrorCode.BM_PHOTO_INVALID,ErrorCode.BM_PHOTO_TOO_LARGE,ErrorCode.BM_PHOTO_UNSUPPORTED).contains(e.getErrorCode());
            tx.system(r->{r.release(id,work.token(),permanent,clock.instant());return null;});throw e;
        } catch(Exception e) {
            tx.system(r->{r.release(id,work.token(),false,clock.instant());return null;});throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        }
    }
    public void cancel(TargetRef target,UUID id){
        enabled();tx.with(target,null,true,false,c->{Asset asset=owned(c,id);if(rows.referenced(id))conflict();rows.cancel(asset.id(),clock.instant());return null;});
    }
    public DisplayContent content(TargetRef target,UUID id) {
        enabled();Asset a=tx.with(target,null,false,false,c->{
            if(c.collection()==null)notFound();Asset asset=rows.asset(id,true);
            if(!asset.collectionId().equals(c.collection().id())||!asset.state().equals("READY")
                    ||!rows.referenced(id)&&(asset.uploader()!=c.actor()||!asset.expiresAt().isAfter(clock.instant())))notFound();return asset;});
        byte[] bytes=storage.read(new BmPhotoStorage.VerifiedObject(a.safeKey(),a.safeType(),a.safeSize(),"verified"),BmPhotoPolicy.MAX_BYTES);
        if(!hashBytes(bytes).equals(a.sha256()))throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        return new DisplayContent(bytes,a.safeType());
    }
    private Asset owned(BmPhotoTransactions.Context c,UUID id) {
        if(id==null||c.collection()==null)notFound();var a=rows.asset(id,true);
        if(!a.collectionId().equals(c.collection().id())||a.uploader()!=c.actor())notFound();return a;
    }
    private void requireLease(Asset asset,UUID token){if(!asset.state().equals("VERIFYING")||!Objects.equals(asset.token(),token)||!asset.leaseUntil().isAfter(clock.instant()))conflict();}
    private UploadResponse uploadResponse(Asset a){if(a.uploadUrl()==null)throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);return new UploadResponse(a.id(),a.uploadUrl(),"PUT",a.headers(),a.uploadUrlExpiresAt());}
    static AssetResponse response(TargetRef target,Asset a){return new AssetResponse(a.id(),a.state(),previewPath(target,a.id()),a.safeType(),a.safeSize(),a.width(),a.height());}
    public static String previewPath(TargetRef target,UUID id){return "/api/v1/admin/bm/"+target.type().resource()+"/"+target.id()+"/photos/"+id+"/content";}
    public static String hash(String value){return hashBytes(value.getBytes(StandardCharsets.UTF_8));}
    private static String hashBytes(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException("SHA-256 unavailable");}}
    private void enabled(){if(!properties.isEnabled())throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);}
    private static void conflict(){throw new BusinessException(ErrorCode.BM_PHOTO_CONFLICT);}
    private static void notFound(){throw new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND);}
}
