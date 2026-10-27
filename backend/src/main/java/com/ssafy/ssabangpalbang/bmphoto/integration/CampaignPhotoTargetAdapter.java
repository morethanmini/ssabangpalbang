package com.ssafy.ssabangpalbang.bmphoto.integration;
import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignUpdateRequest;
import com.ssafy.ssabangpalbang.advertising.service.PresaleCampaignService;
import org.springframework.stereotype.Component;
import java.util.UUID;
@Component
public class CampaignPhotoTargetAdapter implements BmPhotoTargetAdapter {
    private final BmPhotoTargetLocks locks;private final PresaleCampaignService service;
    public CampaignPhotoTargetAdapter(BmPhotoTargetLocks locks,PresaleCampaignService service){this.locks=locks;this.service=service;}
    public boolean supports(BmPhotoTarget type){return type==BmPhotoTarget.PRESALE_CAMPAIGN;}
    public TargetStamp lock(TargetRef ref,Long expected,boolean editable){return locks.lock(ref,expected,editable);}
    public TargetStamp markPhotosChanged(TargetRef ref,TargetStamp stamp,UUID collection,long revision,long actor,String reason){
        var current=service.get(ref.id());var changed=service.update(ref.id(),new CampaignUpdateRequest(stamp.version(),current.details(),reason));
        return new TargetStamp(changed.version(),changed.revision());
    }
}
