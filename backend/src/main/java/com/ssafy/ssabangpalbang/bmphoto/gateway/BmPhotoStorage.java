package com.ssafy.ssabangpalbang.bmphoto.gateway;

import com.ssafy.ssabangpalbang.bmphoto.image.BmPhotoImageSanitizer.SanitizedImage;
import java.time.Instant;
import java.util.Map;
import java.util.function.Consumer;

public interface BmPhotoStorage {
    record PreparedUpload(String uploadKey,String uploadUrl,String method,Map<String,String> requiredHeaders,Instant expiresAt) {
        public PreparedUpload { requiredHeaders=Map.copyOf(requiredHeaders); }
        @Override public String toString() { return "PreparedUpload[redacted, expiresAt="+expiresAt+"]"; }
    }
    record VerifiedObject(String key,String contentType,long sizeBytes,String etag) {}
    PreparedUpload prepare(String contentType,long bytes);
    VerifiedObject verify(String uploadKey,String type,long bytes);
    byte[] read(VerifiedObject object,long byteLimit);
    VerifiedObject store(SanitizedImage image,Consumer<PreparedUpload> reserveBeforePut);
    void delete(String key);
}
