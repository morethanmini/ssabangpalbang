package com.ssafy.ssabangpalbang.bmphoto;

import com.ssafy.ssabangpalbang.bmphoto.gateway.*;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GatewayBmPhotoStorageTest {
    final Clock clock=Clock.fixed(Instant.parse("2026-10-27T04:00:00Z"),ZoneOffset.UTC);
    MockRestServiceServer server;BmPhotoGatewayProperties properties;GatewayBmPhotoStorage storage;
    @BeforeEach void setup() {
        properties=new BmPhotoGatewayProperties();properties.setEnabled(true);properties.setStorageHosts(Set.of("uploads.example.com"));
        var builder=RestClient.builder().baseUrl("https://gateway.example.com");server=MockRestServiceServer.bindTo(builder).build();
        var provider=new StaticListableBeanFactory(Map.of("gateway",builder.build())).getBeanProvider(RestClient.class);
        storage=new GatewayBmPhotoStorage(properties,provider,new SafeStorageHttpClient(properties),clock);
    }
    @Test void preparesOnlyExplicitBmPurposeAndValidatesSignedPut() {
        server.expect(requestTo("https://gateway.example.com/media/upload-url"))
            .andExpect(content().json("{\"fileUsage\":\"BM_AD_IMAGE\",\"contentType\":\"image/jpeg\",\"sizeBytes\":100}"))
            .andRespond(withSuccess(prepared("BM_AD_IMAGE","PUT","https://uploads.example.com/temporary/key?signature=not-real-signature","Content-Type"),MediaType.APPLICATION_JSON));
        var result=storage.prepare("image/jpeg",100);
        assertThat(result.uploadKey()).isEqualTo("bm-images/tmp/key");
        assertThat(result.requiredHeaders()).containsExactlyEntriesOf(Map.of("Content-Type","image/jpeg"));
        assertThat(result.toString()).doesNotContain("not-real-signature");server.verify();
    }
    @Test void wrongPurposeCannotBeDisguisedAsFieldPhoto() {
        server.expect(requestTo("https://gateway.example.com/media/upload-url"))
            .andRespond(withSuccess(prepared("FIELD_PHOTO","PUT","https://uploads.example.com/a","Content-Type"),MediaType.APPLICATION_JSON));
        unavailable(()->storage.prepare("image/jpeg",100));server.verify();
    }
    @Test void signedRequestNeverAcceptsAdminCredentialsOrRedirectTarget() {
        server.expect(requestTo("https://gateway.example.com/media/upload-url"))
            .andRespond(withSuccess(prepared("BM_AD_IMAGE","PUT","https://uploads.example.com/a","Authorization"),MediaType.APPLICATION_JSON));
        unavailable(()->storage.prepare("image/jpeg",100));server.verify();
        var safe=new SafeStorageHttpClient(properties);
        for(String uri:List.of("http://uploads.example.com/a","https://evil.example.com/a","https://user:pw@uploads.example.com/a","https://uploads.example.com@127.0.0.1/a","https://uploads.example.com/a#fragment"))
            unavailable(()->safe.validateUrl(uri));
    }
    @Test void noGatewayOrDisabledFeatureFailsClosed() {
        properties.setEnabled(false);unavailable(()->storage.prepare("image/jpeg",100));
        properties.setEnabled(true);
        var none=new StaticListableBeanFactory().getBeanProvider(RestClient.class);
        unavailable(()->new GatewayBmPhotoStorage(properties,none,new SafeStorageHttpClient(properties),clock).prepare("image/jpeg",100));
    }
    @Test void verifyRequiresMatchingPurposeTypeAndSize() {
        server.expect(requestTo("https://gateway.example.com/media/upload/verify"))
            .andExpect(content().json("{\"fileUsage\":\"BM_AD_IMAGE\",\"uploadKey\":\"bm-images/tmp/key\",\"s3Key\":\"bm-images/tmp/key\",\"expectedContentType\":\"image/jpeg\",\"expectedSizeBytes\":100}"))
            .andRespond(withSuccess("{\"verified\":true,\"fileUsage\":\"BM_AD_IMAGE\",\"s3Key\":\"bm-images/final/key\",\"contentType\":\"image/jpeg\",\"sizeBytes\":99,\"etag\":\"abc\"}",MediaType.APPLICATION_JSON));
        unavailable(()->storage.verify("bm-images/tmp/key","image/jpeg",100));server.verify();
    }
    private static String prepared(String purpose,String method,String url,String header) {
        return "{\"fileUsage\":\""+purpose+"\",\"uploadKey\":\"bm-images/tmp/key\",\"uploadUrl\":\""+url+"\",\"method\":\""+method+"\",\"requiredHeaders\":{\""+header+"\":\"image/jpeg\"},\"expectedSizeBytes\":100,\"expiresAt\":\"2026-10-27T04:05:00Z\"}";
    }
    private static void unavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class).satisfies(e->assertThat(((BusinessException)e).getErrorCode()).isEqualTo(ErrorCode.BM_PHOTO_UNAVAILABLE));
    }
}
