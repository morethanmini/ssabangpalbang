package com.ssafy.ssabangpalbang.identityverification.flow;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.time.Duration;
import java.util.Map;

@ConfigurationProperties("ssabangpalbang.identity-verification")
public record IdentityVerificationSettings(
    @DefaultValue("false") boolean storageEnabled,@DefaultValue("false") boolean apiEnabled,@DefaultValue("TEST") Mode mode,
    @DefaultValue("") String storeId,@DefaultValue("") String channelKey,@DefaultValue("") String apiSecret,
    @DefaultValue("") String consentVersion,@DefaultValue("false") boolean contractApproved,@DefaultValue("false") boolean privacyApproved,
    @DefaultValue("false") boolean backupExclusionVerified,
    @DefaultValue("") String currentNameKeyId,Map<String,String> nameKeys,@DefaultValue("10m") Duration requestTtl,
    @DefaultValue("30d") Duration retentionAfterDecision,@DefaultValue("1m") Duration cleanupInterval) {
    public enum Mode {TEST,LIVE}
    public IdentityVerificationSettings {
        nameKeys=nameKeys==null?Map.of():Map.copyOf(nameKeys);
        if(mode==null||!positive(requestTtl)||requestTtl.compareTo(Duration.ofMinutes(10))>0
            ||!positive(retentionAfterDecision)||retentionAfterDecision.compareTo(Duration.ofDays(30))>0
            ||!positive(cleanupInterval)||cleanupInterval.compareTo(Duration.ofMinutes(1))>0)invalid();
        if(storageEnabled)new VerifiedNameCipher(nameKeys,currentNameKeyId);
        if(apiEnabled&&(!storageEnabled||!contractApproved||!privacyApproved||!backupExclusionVerified||!identifier(storeId,"store-")||!identifier(channelKey,"channel-key-")
            ||apiSecret==null||!apiSecret.matches("[\\x21-\\x7E]{20,5120}")||consentVersion==null||!consentVersion.matches("[A-Za-z0-9._-]{1,64}")))invalid();
    }
    private static boolean positive(Duration v){return v!=null&&!v.isNegative()&&!v.isZero();}
    private static boolean identifier(String v,String prefix){return v!=null&&v.startsWith(prefix)&&v.substring(prefix.length()).matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");}
    private static void invalid(){throw new IllegalArgumentException("Invalid identity verification configuration");}
    @Override public String toString(){return "IdentityVerificationSettings{storage="+storageEnabled+", api="+apiEnabled+", mode="+mode+"}";}
}
