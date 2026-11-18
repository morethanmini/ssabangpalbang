package com.ssafy.ssabangpalbang.bmphoto.integration;
import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.partner.dto.PartnerRequests;
import com.ssafy.ssabangpalbang.partner.service.PartnerProfileService;
import org.springframework.stereotype.Component;
import java.util.UUID;
@Component
public class PartnerPhotoTargetAdapter implements BmPhotoTargetAdapter {
    private final BmPhotoTargetLocks locks;private final PartnerProfileService service;
    public PartnerPhotoTargetAdapter(BmPhotoTargetLocks locks,PartnerProfileService service){this.locks=locks;this.service=service;}
    public boolean supports(BmPhotoTarget type){return type==BmPhotoTarget.PARTNER;}
    public TargetStamp lock(TargetRef ref,Long expected,boolean editable){return locks.lock(ref,expected,editable);}
    public TargetStamp markPhotosChanged(TargetRef ref,TargetStamp stamp,UUID collection,long revision,long actor,String reason){
        var current=service.get(ref.id());service.update(ref.id(),new PartnerRequests.Update(stamp.version(),current.details(),reason));
        return locks.lock(ref,null,false);
    }
}
