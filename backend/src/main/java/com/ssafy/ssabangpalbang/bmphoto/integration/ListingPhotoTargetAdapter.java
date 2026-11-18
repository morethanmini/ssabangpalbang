package com.ssafy.ssabangpalbang.bmphoto.integration;
import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.listing.dto.ListingRequests;
import com.ssafy.ssabangpalbang.listing.service.PropertyListingService;
import org.springframework.stereotype.Component;
import java.util.UUID;
@Component
public class ListingPhotoTargetAdapter implements BmPhotoTargetAdapter {
    private final BmPhotoTargetLocks locks;private final PropertyListingService service;
    public ListingPhotoTargetAdapter(BmPhotoTargetLocks locks,PropertyListingService service){this.locks=locks;this.service=service;}
    public boolean supports(BmPhotoTarget type){return type==BmPhotoTarget.LISTING;}
    public TargetStamp lock(TargetRef ref,Long expected,boolean editable){return locks.lock(ref,expected,editable);}
    public TargetStamp markPhotosChanged(TargetRef ref,TargetStamp stamp,UUID collection,long revision,long actor,String reason){
        var current=service.get(ref.id());var changed=service.update(ref.id(),new ListingRequests.Update(stamp.version(),current.details(),reason));
        return new TargetStamp(changed.version(),changed.detailsRevision());
    }
}
