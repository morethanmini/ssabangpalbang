package com.ssafy.ssabangpalbang.identityverification.flow;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

/** AES-256-GCM with request/member AAD and a key ring for pending-name rotation. */
public final class VerifiedNameCipher {
    private final Map<String,SecretKeySpec> keys;
    private final String current;
    private final SecureRandom random=new SecureRandom();
    public VerifiedNameCipher(Map<String,String> encodedKeys,String currentKeyId) {
        try {
            if(encodedKeys==null || encodedKeys.isEmpty() || currentKeyId==null || !encodedKeys.containsKey(currentKeyId)) throw new IllegalArgumentException();
            var decoded=new HashMap<String,SecretKeySpec>();
            for(var entry:encodedKeys.entrySet()) {
                if(!entry.getKey().matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException();
                byte[] bytes=Base64.getDecoder().decode(entry.getValue());
                try {if(bytes.length!=32)throw new IllegalArgumentException();decoded.put(entry.getKey(),new SecretKeySpec(bytes,"AES"));}
                finally {Arrays.fill(bytes,(byte)0);}
            }
            keys=Map.copyOf(decoded);current=currentKeyId;
        } catch(RuntimeException ignored) {throw new IllegalArgumentException("Invalid verified-name key configuration");}
    }
    public String encrypt(UUID requestId,long memberId,String name) {
        if(!VerifiedIdentityProvider.validName(name)||requestId==null||memberId<=0)throw new IllegalArgumentException("Invalid verified-name input");
        byte[] plain=name.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] nonce=new byte[12];random.nextBytes(nonce);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,keys.get(current),new GCMParameterSpec(128,nonce));
            c.updateAAD(aad(requestId,memberId));byte[] encrypted=c.doFinal(plain);byte[] envelope=new byte[nonce.length+encrypted.length];
            System.arraycopy(nonce,0,envelope,0,nonce.length);System.arraycopy(encrypted,0,envelope,nonce.length,encrypted.length);
            return "v1:"+current+":"+Base64.getEncoder().encodeToString(envelope);
        } catch(Exception ignored){throw new IllegalStateException("Verified name is unavailable");}
        finally {Arrays.fill(plain,(byte)0);}
    }
    public String decrypt(UUID requestId,long memberId,String envelope) {
        byte[] plain=null;
        try {
            if(requestId==null||memberId<=0||envelope==null||envelope.length()>2048)throw new IllegalArgumentException();
            String[] p=envelope.split(":",-1);if(p.length!=3||!p[0].equals("v1")||!keys.containsKey(p[1]))throw new IllegalArgumentException();
            byte[] bytes=Base64.getDecoder().decode(p[2]);if(bytes.length<29||bytes.length>1024)throw new IllegalArgumentException();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,keys.get(p[1]),new GCMParameterSpec(128,bytes,0,12));
            c.updateAAD(aad(requestId,memberId));plain=c.doFinal(bytes,12,bytes.length-12);String name=new String(plain,StandardCharsets.UTF_8);
            if(!VerifiedIdentityProvider.validName(name))throw new IllegalArgumentException();return name;
        } catch(Exception ignored){throw new IllegalStateException("Verified name is unavailable");}
        finally {if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    private static byte[] aad(UUID id,long member){return ("F104:identity-name:v1:"+id+":"+member).getBytes(StandardCharsets.UTF_8);}
    @Override public String toString(){return "VerifiedNameCipher{configured=true}";}
}
