package com.ssafy.ssabangpalbang.bmphoto.service;

import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.TargetRef;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.Clock;

/** Always enforced, including when new uploads are disabled. Caller already holds the target lock. */
@Service("bmPhotoReviewGuard") @Transactional(propagation=Propagation.MANDATORY)
public class BmPhotoReviewGuard {
    private final BmPhotoRepository rows;private final Clock clock;
    public BmPhotoReviewGuard(BmPhotoRepository rows,Clock clock){this.rows=rows;this.clock=clock;}
    public void requireReady(BmPhotoTarget type,long id){
        var collection=rows.collection(new TargetRef(type,id),false,clock.instant());if(collection==null||!collection.managed())return;
        var items=rows.items(collection.id(),collection.revision());
        BmPhotoPolicy.validateManifest(items,rows.representative(collection.id(),collection.revision()));
        BmPhotoPolicy.validateReview(items,type!=BmPhotoTarget.PARTNER);
        for(var item:items){var a=rows.asset(item.assetId(),true);if(!a.collectionId().equals(collection.id())||!a.state().equals("READY")||a.safeDeletedAt()!=null)BmPhotoPolicy.invalid();}
    }
}
