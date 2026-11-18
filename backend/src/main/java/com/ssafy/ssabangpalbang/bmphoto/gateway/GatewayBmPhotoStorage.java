package com.ssafy.ssabangpalbang.bmphoto.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.bmphoto.image.BmPhotoImageSanitizer.SanitizedImage;
import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

@Component
public class GatewayBmPhotoStorage implements BmPhotoStorage {
    private static final String PURPOSE="BM_AD_IMAGE";
    private final BmPhotoGatewayProperties properties;
    private final ObjectProvider<RestClient> clients;
    private final SafeStorageHttpClient http;
    private final Clock clock;
    public GatewayBmPhotoStorage(BmPhotoGatewayProperties properties,@Qualifier("mediaGatewayRestClient") ObjectProvider<RestClient> clients,SafeStorageHttpClient http,Clock clock) {
        this.properties=properties;this.clients=clients;this.http=http;this.clock=clock;
    }
    @Override public PreparedUpload prepare(String type,long bytes) {
        BmPhotoPolicy.validateUpload(type,bytes);
        JsonNode node=post("/media/upload-url",Map.of("fileUsage",PURPOSE,"contentType",type,"sizeBytes",bytes));
        requirePurpose(node);String key=node.path("uploadKey").asText(node.path("s3Key").asText());requireKey(key);
        String url=node.path("uploadUrl").asText(),method=node.path("method").asText();
        if(!"PUT".equals(method)||!node.path("requiredHeaders").isObject()
                ||node.path("expectedSizeBytes").asLong(-1)!=bytes)unavailable();
        http.validateUrl(url);Map<String,String> headers=new LinkedHashMap<>();
        node.path("requiredHeaders").fields().forEachRemaining(e->{if(!e.getValue().isTextual())unavailable();headers.put(e.getKey(),e.getValue().asText());});
        http.validateHeaders(headers,type);Instant expires=instant(node.path("expiresAt").asText());
        if(!expires.isAfter(clock.instant()))unavailable();
        return new PreparedUpload(key,url,method,headers,expires);
    }
    @Override public VerifiedObject verify(String key,String type,long bytes) {
        requireKey(key);
        JsonNode node=post("/media/upload/verify",Map.of("fileUsage",PURPOSE,"uploadKey",key,"s3Key",key,"expectedContentType",type,"expectedSizeBytes",bytes));
        requirePurpose(node);String result=node.path("s3Key").asText();requireKey(result);
        if(result.equals(key)||!node.path("verified").asBoolean(false)||!type.equals(node.path("contentType").asText())||node.path("sizeBytes").asLong(-1)!=bytes
                ||node.path("etag").asText().isBlank())unavailable();
        return new VerifiedObject(result,type,bytes,node.path("etag").asText());
    }
    @Override public byte[] read(VerifiedObject object,long limit) {
        requireKey(object.key());JsonNode node=post("/media/download-url",Map.of("fileUsage",PURPOSE,"s3Key",object.key()));
        requirePurpose(node);
        if(!object.key().equals(node.path("s3Key").asText())||!instant(node.path("expiresAt").asText()).isAfter(clock.instant()))unavailable();
        byte[] bytes=http.get(node.path("downloadUrl").asText(),limit);
        if(bytes.length!=object.sizeBytes())unavailable();return bytes;
    }
    @Override public VerifiedObject store(SanitizedImage image,Consumer<PreparedUpload> reserveBeforePut) {
        byte[] bytes=image.bytes();var upload=prepare(image.contentType(),bytes.length);
        reserveBeforePut.accept(upload);
        http.put(upload,bytes,image.contentType());var verified=verify(upload.uploadKey(),image.contentType(),bytes.length);
        // Final keys must not be the still-writable signed-PUT object.
        if(verified.key().equals(upload.uploadKey()))unavailable();return verified;
    }
    @Override public void delete(String key) {
        requireKey(key);JsonNode node=post("/media/delete",Map.of("fileUsage",PURPOSE,"s3Key",key));requirePurpose(node);
        if(!key.equals(node.path("s3Key").asText())||!node.path("deleted").asBoolean())unavailable();
    }
    private JsonNode post(String path,Object body) {
        if(!properties.isEnabled())unavailable();RestClient client=clients.getIfAvailable();if(client==null)unavailable();
        try { JsonNode node=client.post().uri(path).body(body).retrieve().body(JsonNode.class);if(node==null||!node.isObject())unavailable();return node; }
        catch(BusinessException e) { throw e; }
        catch(RestClientResponseException e) {throw new BusinessException(e.getStatusCode().value()==404?ErrorCode.BM_PHOTO_NOT_FOUND:ErrorCode.BM_PHOTO_UNAVAILABLE);}
        catch(Exception e) { throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE); }
    }
    private static Instant instant(String value) { try{return Instant.parse(value);}catch(Exception e){throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);} }
    private static void requirePurpose(JsonNode node) { if(!PURPOSE.equals(node.path("fileUsage").asText()))unavailable(); }
    private static void requireKey(String key) { if(key==null||!key.startsWith("bm-images/")||key.length()>500||key.contains("..")||key.codePoints().anyMatch(c->c<32||c==127))unavailable(); }
    private static void unavailable() { throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE); }
}
