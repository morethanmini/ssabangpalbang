package com.ssafy.ssabangpalbang.inquiry.workflow;
import org.springframework.boot.context.properties.*;
import org.springframework.context.annotation.Configuration;
import java.util.Base64;
@ConfigurationProperties("app.inquiry")
public record InquiryPolicy(boolean enabled,int evidenceRetentionDays,String consentVersion,String consentNotice,String encryptionKey,boolean cleanupEnabled,
        boolean qualificationEnabled,String qualificationPolicyVersion) {
    @org.springframework.boot.context.properties.bind.ConstructorBinding
    public InquiryPolicy {}
    public InquiryPolicy(boolean enabled,int days,String version,String notice,String key,boolean cleanup) {
        this(enabled,days,version,notice,key,cleanup,false,null);
    }
    public boolean ready(){return enabled&&cleanupEnabled&&evidenceRetentionDays>0&&evidenceRetentionDays<=3650
        &&consentVersion!=null&&!consentVersion.isBlank()&&consentVersion.length()<=100
        &&consentNotice!=null&&!consentNotice.isBlank()&&key()!=null;}
    byte[] key(){try{byte[] k=Base64.getDecoder().decode(encryptionKey);return k.length==32?k:null;}catch(RuntimeException e){return null;}}
    public boolean qualificationReady(){return ready()&&qualificationEnabled&&qualificationPolicyVersion!=null
        &&!qualificationPolicyVersion.isBlank()&&qualificationPolicyVersion.length()<=100;}
    @Override public String toString(){return "InquiryPolicy{enabled="+enabled+"}";}
    @Configuration(proxyBeanMethods=false) @EnableConfigurationProperties(InquiryPolicy.class)
    public static class Registration {}
}
