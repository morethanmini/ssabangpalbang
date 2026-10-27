package com.ssafy.ssabangpalbang.bmphoto;

import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoOperation;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.PhotoItem;
import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

class BmPhotoPolicyTest {
    @Test void uploadBounds() {
        assertThatCode(() -> BmPhotoPolicy.validateUpload("image/jpeg",1)).doesNotThrowAnyException();
        assertThatCode(() -> BmPhotoPolicy.validateUpload("image/png",10*1024*1024)).doesNotThrowAnyException();
        assertCode(() -> BmPhotoPolicy.validateUpload("image/jpeg",0),ErrorCode.BM_PHOTO_INVALID);
        assertCode(() -> BmPhotoPolicy.validateUpload("image/png",10*1024*1024+1),ErrorCode.BM_PHOTO_TOO_LARGE);
        for(String type:Arrays.asList(null,"image/webp","image/svg+xml","text/html","image/jpeg;foo=bar"))
            assertCode(() -> BmPhotoPolicy.validateUpload(type,100),ErrorCode.BM_PHOTO_UNSUPPORTED);
    }
    @Test void manifestBounds() {
        var items=IntStream.range(0,20).mapToObj(i->new PhotoItem(UUID.randomUUID(),null)).toList();
        assertThatCode(() -> BmPhotoPolicy.validateManifest(items,items.get(0).assetId())).doesNotThrowAnyException();
        assertThatCode(() -> BmPhotoPolicy.validateManifest(List.of(),null)).doesNotThrowAnyException();
        var tooMany=new ArrayList<>(items);tooMany.add(new PhotoItem(UUID.randomUUID(),"근거"));
        assertCode(() -> BmPhotoPolicy.validateManifest(tooMany,items.get(0).assetId()),ErrorCode.BM_PHOTO_INVALID);
        assertCode(() -> BmPhotoPolicy.validateManifest(items,null),ErrorCode.BM_PHOTO_INVALID);
        assertCode(() -> BmPhotoPolicy.validateManifest(items,UUID.randomUUID()),ErrorCode.BM_PHOTO_INVALID);
        assertCode(() -> BmPhotoPolicy.validateManifest(List.of(items.get(0),items.get(0)),items.get(0).assetId()),ErrorCode.BM_PHOTO_INVALID);
        assertCode(() -> BmPhotoPolicy.validateManifest(List.of(new PhotoItem(null,"근거")),null),ErrorCode.BM_PHOTO_INVALID);
        assertCode(() -> BmPhotoPolicy.validateManifest(List.of(new PhotoItem(items.get(0).assetId(),"x".repeat(501))),items.get(0).assetId()),ErrorCode.BM_PHOTO_INVALID);
    }
    @Test void reviewRequiresEvidenceButDraftAllowsMissingEvidence() {
        var id=UUID.randomUUID();
        assertThatCode(() -> BmPhotoPolicy.validateManifest(List.of(new PhotoItem(id,null)),id)).doesNotThrowAnyException();
        assertCode(() -> BmPhotoPolicy.validateReview(List.of(new PhotoItem(id,"  ")),true),ErrorCode.BM_PHOTO_INVALID);
        assertCode(() -> BmPhotoPolicy.validateReview(List.of(),true),ErrorCode.BM_PHOTO_INVALID);
        assertThatCode(() -> BmPhotoPolicy.validateReview(List.of(),false)).doesNotThrowAnyException();
        assertThatCode(() -> BmPhotoPolicy.validateReview(List.of(new PhotoItem(id,"계약 자료 17")),true)).doesNotThrowAnyException();
    }
    @Test void onlyCanonicalTargetNamesAreAccepted() {
        assertThat(BmPhotoTarget.fromResource("listings")).isEqualTo(BmPhotoTarget.LISTING);
        assertThat(BmPhotoTarget.fromResource("partners")).isEqualTo(BmPhotoTarget.PARTNER);
        assertThat(BmPhotoTarget.fromResource("presale-campaigns")).isEqualTo(BmPhotoTarget.PRESALE_CAMPAIGN);
        for(String value:List.of("FIELD_PHOTO","property-listings","../partners","LISTING"))
            assertCode(() -> BmPhotoTarget.fromResource(value),ErrorCode.BM_PHOTO_NOT_FOUND);
    }
    @Test void requestIdDifferentBodyConflicts() {
        var op=BmPhotoOperation.pending(UUID.randomUUID(),3L,UUID.randomUUID(),"APPLY",UUID.randomUUID(),"a".repeat(64),Instant.EPOCH);
        assertThatCode(() -> op.requireFingerprint("a".repeat(64))).doesNotThrowAnyException();
        assertCode(() -> op.requireFingerprint("b".repeat(64)),ErrorCode.BM_PHOTO_CONFLICT);
    }
    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class)
            .satisfies(e->assertThat(((BusinessException)e).getErrorCode()).isEqualTo(code));
    }
}
