package com.ssafy.ssabangpalbang.bmphoto.integration;

import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import java.util.UUID;

public interface BmPhotoTargetAdapter {
    boolean supports(BmPhotoTarget type);
    /** Called within the current BM-admin transaction, preserving business/office/target lock ordering. */
    TargetStamp lock(TargetRef target,Long expectedVersion,boolean editable);
    TargetStamp markPhotosChanged(TargetRef target,TargetStamp stamp,UUID collectionId,long photoRevision,long adminId,String reason);
}
