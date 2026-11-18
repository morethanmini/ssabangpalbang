package com.ssafy.ssabangpalbang.bmphoto.service;

import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoResponses.*;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoGatewayProperties;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;

@Service
public class BmPhotoManifestService {
    private final BmPhotoTransactions tx;private final BmPhotoRepository rows;private final Clock clock;private final BmPhotoGatewayProperties properties;
    public BmPhotoManifestService(BmPhotoTransactions tx,BmPhotoRepository rows,Clock clock,BmPhotoGatewayProperties properties){this.tx=tx;this.rows=rows;this.clock=clock;this.properties=properties;}
    public PhotoSetResponse get(TargetRef target){return tx.with(target,null,false,false,c->snapshot(target,c.stamp(),c.collection()));}
    public PhotoSetResponse replace(TargetRef target,Replace request){
        if(!properties.isEnabled())throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        if(request==null||request.clientRequestId()==null||request.expectedTargetVersion()==null||request.expectedTargetVersion()<0
                ||request.expectedPhotoRevision()==null||request.expectedPhotoRevision()<0)BmPhotoPolicy.invalid();
        BmPhotoPolicy.validateManifest(request.orderedItems(),request.representativeAssetId());BmPhotoPolicy.text(request.reason(),500,true);
        String fingerprint=BmPhotoUploadService.hash(rows.json(request));
        // Acquire the current target before testing an idempotent replay; an already applied request has an older version.
        return tx.with(target,null,true,true,c->{
            var op=rows.operation(c.collection().id(),c.actor(),"APPLY",request.clientRequestId());
            if(op!=null){if(!op.fingerprint().equals(fingerprint))conflict();return snapshot(target,c.stamp(),c.collection());}
            if(c.stamp().version()!=request.expectedTargetVersion()||c.collection().revision()!=request.expectedPhotoRevision())conflict();
            var previous=rows.items(c.collection().id(),c.collection().revision());UUID oldCover=rows.representative(c.collection().id(),c.collection().revision());
            for(var item:request.orderedItems()){
                var a=rows.asset(item.assetId(),true);
                if(!a.collectionId().equals(c.collection().id()))throw new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND);
                if(!a.state().equals("READY")||a.safeDeletedAt()!=null||!a.expiresAt().isAfter(clock.instant())&&!rows.referenced(a.id()))conflict();
            }
            UUID operation=rows.newOperation(c.collection().id(),c.actor(),"APPLY",request.clientRequestId(),fingerprint,null,clock.instant());
            if(previous.equals(request.orderedItems())&&Objects.equals(oldCover,request.representativeAssetId())){
                var result=snapshot(target,c.stamp(),c.collection());rows.finishOperation(operation,result);return result;
            }
            long revision=Math.addExact(c.collection().revision(),1);
            var changed=c.adapter().markPhotosChanged(target,c.stamp(),c.collection().id(),revision,c.actor(),request.reason());
            rows.appendRevision(c.collection().id(),revision,request.representativeAssetId(),c.actor(),changed,request.reason(),request.orderedItems(),clock.instant());
            var result=snapshot(target,changed,new BmPhotoRepository.CollectionRow(c.collection().id(),revision,true));rows.finishOperation(operation,result);return result;
        });
    }
    private PhotoSetResponse snapshot(TargetRef target,TargetStamp stamp,BmPhotoRepository.CollectionRow collection){
        if(collection==null)return new PhotoSetResponse(stamp.version(),stamp.detailsRevision(),0,null,List.of());
        var items=rows.items(collection.id(),collection.revision()).stream().map(item->{var a=rows.asset(item.assetId(),false);
            return new PhotoResponse(a.id(),BmPhotoUploadService.previewPath(target,a.id()),a.safeType(),a.safeSize(),a.width(),a.height(),item.rightsEvidence());}).toList();
        return new PhotoSetResponse(stamp.version(),stamp.detailsRevision(),collection.revision(),rows.representative(collection.id(),collection.revision()),items);
    }
    private static void conflict(){throw new BusinessException(ErrorCode.BM_PHOTO_CONFLICT);}
}
