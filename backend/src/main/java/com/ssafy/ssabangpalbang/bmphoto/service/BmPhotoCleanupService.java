package com.ssafy.ssabangpalbang.bmphoto.service;

import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoResponses.CleanupResult;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoStorage;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository.Asset;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class BmPhotoCleanupService {
    private final BmPhotoTransactions tx;private final BmPhotoRepository rows;private final BmPhotoStorage storage;private final Clock clock;
    public BmPhotoCleanupService(BmPhotoTransactions tx,BmPhotoRepository rows,BmPhotoStorage storage,Clock clock){this.tx=tx;this.rows=rows;this.storage=storage;this.clock=clock;}
    private record Job(Asset asset,boolean preserve,List<BmPhotoRepository.Intent> intents) {}
    public CleanupResult runOnce(Instant now,int limit){
        if(now==null||limit<1||limit>100)BmPhotoPolicy.invalid();int done=0,failed=0;
        for(UUID id:rows.cleanupCandidates(now,limit)){
            try {
                Job job=tx.system(r->{Asset snapshot=r.asset(id,false);r.lockCollection(snapshot.collectionId());Asset a=r.asset(id,true);
                    if(a.expiresAt().isAfter(now)||a.state().equals("VERIFYING")&&a.leaseUntil().isAfter(now))return null;
                    boolean preserve=r.referenced(id);if(!preserve)r.expire(id,now);return new Job(a,preserve,r.intents(id));});
                if(job==null)continue;clean(job,now);done++;
            } catch(BusinessException e){failed++;}
        }
        return new CleanupResult(done,failed);
    }
    private void clean(Job job,Instant now){
        Asset a=job.asset();
        if(a.rawDeletedAt()==null){
            // Delete known temporary bytes even when their content cannot pass verify.
            remove(a.uploadKey());
            String original=a.originalKey();if(original==null&&a.uploadKey()!=null)original=resolve(a.uploadKey(),a.type(),a.size());
            remove(original);tx.system(r->{r.rawDeleted(a.id(),now);return null;});
        }
        for(var intent:job.intents()){
            if(intent.tempDeletedAt()==null){remove(intent.uploadKey());tx.system(r->{r.intentTempDeleted(intent.id(),now);return null;});}
            String key=intent.finalKey();if(key==null){key=resolve(intent.uploadKey(),intent.type(),intent.size());String resolved=key;if(key!=null)tx.system(r->{r.resolveIntent(intent.uploadKey(),resolved);return null;});}
            if(intent.finalDeletedAt()==null&&!(job.preserve()&&Objects.equals(key,a.safeKey()))){remove(key);tx.system(r->{r.intentFinalDeleted(intent.id(),now);return null;});}
        }
        if(!job.preserve()&&a.safeDeletedAt()==null){remove(a.safeKey());tx.system(r->{r.safeDeleted(a.id(),now);return null;});}
    }
    private String resolve(String key,String type,long size){
        try{return storage.verify(key,type,size).key();}
        catch(BusinessException e){if(e.getErrorCode()==ErrorCode.BM_PHOTO_NOT_FOUND)return null;throw e;}
    }
    private void remove(String key){if(key==null)return;try{storage.delete(key);}catch(BusinessException e){if(e.getErrorCode()!=ErrorCode.BM_PHOTO_NOT_FOUND)throw e;}}
}
