package com.ssafy.ssabangpalbang.identityverification.portone;

import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider;
import org.springframework.web.client.RestClient;

/** Legacy metadata-only TEST lookup. Not a Spring bean, member verification or residence badge. */
public final class PortOneTestIdentityVerificationProvider implements IdentityVerificationProvider {
    private final PortOneLookupClient client;
    public PortOneTestIdentityVerificationProvider(String storeId,String channelKey,String apiSecret) {
        this(httpBuilder(),storeId,channelKey,apiSecret);
    }
    PortOneTestIdentityVerificationProvider(RestClient.Builder builder,String storeId,String channelKey,String apiSecret) {
        client=new PortOneLookupClient(builder,storeId,channelKey,apiSecret,"TEST");
    }
    static RestClient.Builder httpBuilder(){return PortOneLookupClient.httpBuilder();}
    @Override public String code(){return "PORTONE_V2_TEST";}
    @Override public LookupResult lookup(String reference){return client.lookup(reference,false).metadata();}
    @Override public String toString(){return "PortOneTestIdentityVerificationProvider{mode=TEST}";}
}
