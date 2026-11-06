package com.ssafy.ssabangpalbang.identityverification.portone;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationSettings.Mode;
import com.ssafy.ssabangpalbang.identityverification.flow.VerifiedIdentityProvider;
import org.springframework.web.client.RestClient;

/** Server adapter, instantiated only by explicitly enabled configuration. */
public final class PortOneVerifiedIdentityProvider implements VerifiedIdentityProvider {
    private final PortOneLookupClient client;
    private final Mode mode;
    public PortOneVerifiedIdentityProvider(String store,String channel,String secret,Mode mode){this(PortOneLookupClient.httpBuilder(),store,channel,secret,mode);}
    PortOneVerifiedIdentityProvider(RestClient.Builder builder,String store,String channel,String secret,Mode mode){
        if(mode==null)throw new IllegalArgumentException("Invalid identity verification mode");
        this.mode=mode;client=new PortOneLookupClient(builder,store,channel,secret,mode.name());
    }
    @Override public String code(){return "PORTONE_V2_"+mode.name();}
    @Override public IdentityResult lookupIdentity(String ref){return client.lookup(ref,true);}
    @Override public String toString(){return "PortOneVerifiedIdentityProvider{mode="+mode+"}";}
}
