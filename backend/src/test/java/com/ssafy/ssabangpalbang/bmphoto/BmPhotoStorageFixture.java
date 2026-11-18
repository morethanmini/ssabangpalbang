package com.ssafy.ssabangpalbang.bmphoto;

import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoStorage;
import com.ssafy.ssabangpalbang.bmphoto.image.BmPhotoImageSanitizer.SanitizedImage;
import com.ssafy.ssabangpalbang.global.error.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;

/** Byte-preserving external-storage substitute; no administrator authentication is replaced. */
public class BmPhotoStorageFixture implements BmPhotoStorage {
    public final Map<String,byte[]> objects=new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String,VerifiedObject> verified=new HashMap<>();private final Clock clock;
    public boolean failReads,failDeletes,failVerifies;public Duration uploadTtl=Duration.ofMinutes(5);public Runnable afterStore=()->{};
    public BmPhotoStorageFixture(Clock clock){this.clock=clock;}
    public void reset(){objects.clear();verified.clear();failReads=false;failDeletes=false;failVerifies=false;uploadTtl=Duration.ofMinutes(5);afterStore=()->{};}
    public PreparedUpload prepare(String type,long bytes){String key="bm-images/tmp/"+UUID.randomUUID();return new PreparedUpload(key,"https://storage.example.test/"+key,"PUT",Map.of("Content-Type",type),clock.instant().plus(uploadTtl));}
    public void put(String url,byte[] bytes){objects.put(url.substring("https://storage.example.test/".length()),bytes.clone());}
    public VerifiedObject verify(String key,String type,long bytes){
        if(failVerifies)throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        if(verified.containsKey(key))return verified.get(key);byte[] data=objects.get(key);
        if(data==null)throw new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND);
        if(data.length!=bytes)throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        String stable="bm-images/final/"+UUID.randomUUID();objects.put(stable,data.clone());var result=new VerifiedObject(stable,type,bytes,"etag");verified.put(key,result);return result;
    }
    public byte[] read(VerifiedObject object,long limit){if(failReads)throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);byte[] bytes=objects.get(object.key());if(bytes==null)throw new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND);return bytes.clone();}
    public VerifiedObject store(SanitizedImage image,Consumer<PreparedUpload> reserve){byte[] bytes=image.bytes();var upload=prepare(image.contentType(),bytes.length);reserve.accept(upload);put(upload.uploadUrl(),bytes);var result=verify(upload.uploadKey(),image.contentType(),bytes.length);afterStore.run();return result;}
    public void delete(String key){if(failDeletes)throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);objects.remove(key);}
}
