package com.ssafy.ssabangpalbang.bmphoto.controller;

import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoResponses.*;
import com.ssafy.ssabangpalbang.bmphoto.service.*;
import com.ssafy.ssabangpalbang.global.response.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.*;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @Validated
@RequestMapping("/api/v1/admin/bm/{resource}/{targetId}/photos")
@Tag(name="관리자 광고 사진",description="실제 BM 관리자 세션·CSRF 전용. 업로드 성공은 검수/광고 공개가 아닙니다.")
public class AdminBmPhotoController {
    private final BmPhotoUploadService uploads;private final BmPhotoManifestService photos;
    public AdminBmPhotoController(BmPhotoUploadService uploads,BmPhotoManifestService photos){this.uploads=uploads;this.photos=photos;}
    @GetMapping @Operation(summary="현재 적용된 사진·대표·순서 및 자료 버전 조회")
    public ResponseEntity<ApiResponse<PhotoSetResponse>> get(@PathVariable String resource,@PathVariable @Positive long targetId){return ok(Code.BM_PHOTOS_READ,photos.get(target(resource,targetId)));}
    @PostMapping("/uploads") @Operation(summary="관리자 사진 업로드 준비",description="파일만 PUT하고 complete까지 성공해야 READY. 같은 UUID/본문은 같은 자산 반환. 200 응답, no-store.")
    public ResponseEntity<ApiResponse<UploadResponse>> prepare(@PathVariable String resource,@PathVariable @Positive long targetId,@Valid @RequestBody Prepare body){return ok(Code.BM_PHOTO_PREPARED,uploads.prepare(target(resource,targetId),body));}
    @PostMapping("/uploads/{assetId}/complete") @Operation(summary="실파일 검증·메타데이터 제거·표시용 사본 확정")
    public ResponseEntity<ApiResponse<AssetResponse>> complete(@PathVariable String resource,@PathVariable @Positive long targetId,@PathVariable UUID assetId,@Valid @RequestBody Complete body){return ok(Code.BM_PHOTO_COMPLETED,uploads.complete(target(resource,targetId),assetId,body));}
    @DeleteMapping("/uploads/{assetId}") @Operation(summary="본인 미적용 업로드 취소",description="현재·과거 적용된 사진에는 사용 불가. 목록 제거는 photos PUT으로 처리.")
    public ResponseEntity<ApiResponse<Void>> cancel(@PathVariable String resource,@PathVariable @Positive long targetId,@PathVariable UUID assetId){uploads.cancel(target(resource,targetId),assetId);return ok(Code.BM_PHOTO_CANCELLED,null);}
    @PutMapping @Operation(summary="사진 목록 전체 적용",description="대표/순서/근거 실제 변경 시 기존 승인 해제·자료 revision 증가·DRAFT 복귀. stale 버전 409.")
    public ResponseEntity<ApiResponse<PhotoSetResponse>> replace(@PathVariable String resource,@PathVariable @Positive long targetId,@Valid @RequestBody Replace body){return ok(Code.BM_PHOTOS_APPLIED,photos.replace(target(resource,targetId),body));}
    @GetMapping("/{assetId}/content") @Operation(summary="BM 관리자 인증 표시용 사본 조회",description="미적용 사진은 업로드한 관리자만 조회. 원본/서명 GET URL을 반환하지 않음.")
    public ResponseEntity<byte[]> content(@PathVariable String resource,@PathVariable @Positive long targetId,@PathVariable UUID assetId){
        var result=uploads.content(target(resource,targetId),assetId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff")
            .header("Content-Disposition","inline").contentType(MediaType.parseMediaType(result.contentType())).body(result.bytes());
    }
    private static TargetRef target(String resource,long id){return new TargetRef(BmPhotoTarget.fromResource(resource),id);}
    private static <T>ResponseEntity<ApiResponse<T>> ok(Code code,T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(code,body));}
    private enum Code implements ResponseCode {
        BM_PHOTOS_READ("광고 사진을 조회했습니다."),BM_PHOTO_PREPARED("사진 업로드를 준비했습니다."),BM_PHOTO_COMPLETED("표시용 사진을 준비했습니다. 적용 후 재검수가 필요합니다."),BM_PHOTO_CANCELLED("미적용 업로드를 취소했습니다."),BM_PHOTOS_APPLIED("광고 사진을 저장했습니다. 변경 사항은 재검수가 필요합니다.");
        private final String message;Code(String message){this.message=message;}public String getCode(){return name();}public String getMessage(){return message;}
    }
}
