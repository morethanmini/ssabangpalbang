package com.ssafy.ssabangpalbang.bmphoto.gateway;

import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.springframework.stereotype.Component;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/** Only storage hosts explicitly configured by the operator; never follows redirects or forwards credentials. */
@Component
public class SafeStorageHttpClient {
    private final BmPhotoGatewayProperties properties;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final Set<String> HEADERS=Set.of("content-type","content-md5","x-amz-checksum-sha256","x-amz-checksum-crc32","x-amz-server-side-encryption");
    public SafeStorageHttpClient(BmPhotoGatewayProperties properties) { this.properties=properties; }
    public URI validateUrl(String value) {
        try {
            URI uri=URI.create(value);String host=uri.getHost();
            if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||uri.getRawUserInfo()!=null||uri.getFragment()!=null
                    ||uri.getPort()!=-1&&uri.getPort()!=443||host.equalsIgnoreCase("localhost")||host.endsWith(".local")
                    ||host.indexOf(':')>=0||host.matches("[0-9.]+")||properties.getStorageHosts()==null
                    ||properties.getStorageHosts().stream().noneMatch(h->host.equalsIgnoreCase(h)))unavailable();
            return uri;
        } catch(BusinessException e) { throw e; }
        catch(Exception e) { throw unavailableException(); }
    }
    public void validateHeaders(Map<String,String> headers,String type) {
        if(headers==null||headers.size()>HEADERS.size())unavailable();
        boolean found=false;Set<String> seen=new HashSet<>();
        for(var entry:headers.entrySet()) {
            if(entry.getKey()==null||entry.getValue()==null)unavailable();
            String name=entry.getKey().toLowerCase(Locale.ROOT),value=entry.getValue();
            if(!HEADERS.contains(name)||!seen.add(name)||value.length()>500||value.indexOf('\r')>=0||value.indexOf('\n')>=0)unavailable();
            if(name.equals("content-type")) { found=true;if(!type.equals(value))unavailable(); }
        }
        if(!found)unavailable();
    }
    public byte[] get(String url,long limit) {
        if(limit<1||limit>BmPhotoPolicy.MAX_BYTES)unavailable();
        var request=HttpRequest.newBuilder(validateUrl(url)).timeout(Duration.ofSeconds(30)).GET().build();
        try {
            var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
            try(var body=response.body();var out=new ByteArrayOutputStream()) {
                if(response.statusCode()!=200)unavailable();
                if(response.headers().firstValueAsLong("Content-Length").orElse(0)>limit)BmPhotoPolicy.fail(ErrorCode.BM_PHOTO_TOO_LARGE);
                byte[] buffer=new byte[8192];int read;
                while((read=body.read(buffer))!=-1) { if((long)out.size()+read>limit)BmPhotoPolicy.fail(ErrorCode.BM_PHOTO_TOO_LARGE);out.write(buffer,0,read); }
                return out.toByteArray();
            }
        } catch(BusinessException e) { throw e; }
        catch(InterruptedException e) { Thread.currentThread().interrupt();throw unavailableException(); }
        catch(Exception e) { throw unavailableException(); }
    }
    public void put(BmPhotoStorage.PreparedUpload upload,byte[] bytes,String type) {
        if(!"PUT".equals(upload.method()))unavailable();validateHeaders(upload.requiredHeaders(),type);
        var builder=HttpRequest.newBuilder(validateUrl(upload.uploadUrl())).timeout(Duration.ofSeconds(30));
        upload.requiredHeaders().forEach(builder::header);
        try {
            var response=http.send(builder.PUT(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(),HttpResponse.BodyHandlers.discarding());
            if(response.statusCode()<200||response.statusCode()>299)unavailable();
        } catch(InterruptedException e) { Thread.currentThread().interrupt();throw unavailableException(); }
        catch(BusinessException e) { throw e; }
        catch(Exception e) { throw unavailableException(); }
    }
    private static void unavailable() { throw unavailableException(); }
    private static BusinessException unavailableException() { return new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE); }
}
