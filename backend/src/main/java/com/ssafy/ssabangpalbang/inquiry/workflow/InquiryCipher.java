package com.ssafy.ssabangpalbang.inquiry.workflow;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

@Component @RequiredArgsConstructor
public class InquiryCipher {
    private final InquiryPolicy policy;
    private static final SecureRandom RANDOM=new SecureRandom();
    public String encrypt(String value,String context) {
        try{
            byte[] iv=new byte[12];RANDOM.nextBytes(iv);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key(),"AES"),new GCMParameterSpec(128,iv));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted=c.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(12+encrypted.length).put(iv).put(encrypted).array());
        }catch(GeneralSecurityException|IllegalArgumentException e){throw unavailable();}
    }
    public String decrypt(String value,String context) {
        try{
            byte[] all=Base64.getDecoder().decode(value);if(all.length<28)throw unavailable();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key(),"AES"),new GCMParameterSpec(128,Arrays.copyOf(all,12)));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(Arrays.copyOfRange(all,12,all.length)),StandardCharsets.UTF_8);
        }catch(GeneralSecurityException|IllegalArgumentException e){throw unavailable();}
    }
    public String fingerprint(String value) {
        try{
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key(),"HmacSHA256"));
            byte[] derived=mac.doFinal("bm-inquiry-fingerprint-v1".getBytes(StandardCharsets.UTF_8));
            mac.init(new SecretKeySpec(derived,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException e){throw unavailable();}
    }
    private byte[] key(){byte[] k=policy.key();if(k==null)throw unavailable();return k;}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.INQUIRY_UNAVAILABLE);}
}
