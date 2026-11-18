package com.ssafy.ssabangpalbang.identityverification.portone;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.*;
import com.ssafy.ssabangpalbang.identityverification.flow.VerifiedIdentityProvider;
import com.ssafy.ssabangpalbang.identityverification.flow.VerifiedIdentityProvider.IdentityResult;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import java.net.http.HttpClient;
import java.time.*;
import java.util.regex.Pattern;

/** Shared fixed-origin transport: no logging, raw results, redirects or application retries. */
final class PortOneLookupClient {
    private static final int MAX=65_536;
    private static final Pattern REFERENCE=Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,127}");
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final RestClient client;
    private final String store,channel,code,mode;
    PortOneLookupClient(RestClient.Builder builder,String store,String channel,String secret,String mode) {
        if(builder==null||!identifier(store,"store-")||!identifier(channel,"channel-key-")||secret==null
            ||!secret.matches("[\\x21-\\x7E]{20,5120}")||!("TEST".equals(mode)||"LIVE".equals(mode)))
            throw new IllegalArgumentException("Invalid PortOne test configuration");
        this.store=store;this.channel=channel;this.mode=mode;this.code="PORTONE_V2_"+mode;
        client=builder.clone().baseUrl("https://api.portone.io").defaultHeader(HttpHeaders.AUTHORIZATION,"PortOne "+secret).build();
    }
    static RestClient.Builder httpBuilder() {
        var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
        var factory=new JdkClientHttpRequestFactory(http);factory.setReadTimeout(Duration.ofSeconds(5));return RestClient.builder().requestFactory(factory);
    }
    IdentityResult lookup(String ref,boolean requireName) {
        if(ref==null||!REFERENCE.matcher(ref).matches())throw new IllegalArgumentException("Invalid identity verification reference");
        try {
            return client.get().uri("/identity-verifications/{id}?storeId={store}",ref,store).accept(MediaType.APPLICATION_JSON)
                .exchange((req,res)->{
                    // Close FIRST: Spring response.close would otherwise drain rejected bodies.
                    try(var stream=res.getBody()) {
                        var types=res.getHeaders().get(HttpHeaders.CONTENT_TYPE);
                        int status=res.getStatusCode().value();
                        if(requireName&&(status==429||status>=500))throw new VerifiedIdentityProvider.LookupUnavailableException();
                        if(status!=200||types==null||types.size()!=1)return failed(ref);
                        var type=res.getHeaders().getContentType();
                        if(type==null||!"application".equalsIgnoreCase(type.getType())||!"json".equalsIgnoreCase(type.getSubtype())
                            ||res.getHeaders().getContentLength()>MAX)return failed(ref);
                        byte[] body=stream.readNBytes(MAX+1);
                        return body.length>MAX?failed(ref):map(ref,JSON.readValue(body,Payload.class),requireName);
                    }
                });
        } catch(VerifiedIdentityProvider.LookupUnavailableException unavailable){throw unavailable;}
        catch(ResourceAccessException ignored){
            if(requireName)throw new VerifiedIdentityProvider.LookupUnavailableException();
            return failed(ref);
        } catch(RuntimeException ignored){return failed(ref);}
    }
    private IdentityResult map(String ref,Payload p,boolean requireName) {
        if(p==null||!ref.equals(text(p.id))||!"V2".equals(text(p.version))||p.channel==null||!mode.equals(text(p.channel.type))
            ||!channel.equals(text(p.channel.key))||!"INICIS_UNIFIED".equals(text(p.channel.pgProvider)))return failed(ref);
        if("READY".equals(text(p.status)))return new IdentityResult(new LookupResult(code,ref,ProviderStatus.PENDING,null),null);
        if(!"VERIFIED".equals(text(p.status))||text(p.verifiedAt)==null||text(p.requestedAt)==null)return failed(ref);
        Instant completed=Instant.parse(text(p.verifiedAt));if(completed.isBefore(Instant.parse(text(p.requestedAt))))return failed(ref);
        String name=requireName&&p.verifiedCustomer!=null?text(p.verifiedCustomer.name):null;
        if(requireName&&!VerifiedIdentityProvider.validName(name))return failed(ref);
        return new IdentityResult(new LookupResult(code,ref,ProviderStatus.SUCCEEDED,completed),name);
    }
    private IdentityResult failed(String ref){return new IdentityResult(new LookupResult(code,ref,ProviderStatus.FAILED,null),null);}
    private static String text(JsonNode n){return n!=null&&n.isTextual()?n.textValue():null;}
    private static boolean identifier(String v,String prefix){return v!=null&&v.startsWith(prefix)&&v.substring(prefix.length()).matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");}
    @JsonIgnoreProperties(ignoreUnknown=true) private record Payload(JsonNode status,JsonNode id,Channel channel,JsonNode version,JsonNode verifiedAt,JsonNode requestedAt,Customer verifiedCustomer){}
    @JsonIgnoreProperties(ignoreUnknown=true) private record Channel(JsonNode type,JsonNode key,JsonNode pgProvider){}
    @JsonIgnoreProperties(ignoreUnknown=true) private record Customer(JsonNode name){}
}
