package com.ssafy.ssabangpalbang.inquiry;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class InquiryCipherTest {
    @Test void encryptsWithRandomNonceAndBindsCiphertextToInquiry() {
        var p=new InquiryPolicy(true,30,"test-v1","synthetic notice",java.util.Base64.getEncoder().encodeToString(new byte[32]),true);
        var cipher=new InquiryCipher(p);
        var a=cipher.encrypt("synthetic-contact","inquiry-1");
        var b=cipher.encrypt("synthetic-contact","inquiry-1");
        assertThat(a).isNotEqualTo(b).doesNotContain("synthetic-contact");
        assertThat(cipher.decrypt(a,"inquiry-1")).isEqualTo("synthetic-contact");
        assertThatThrownBy(()->cipher.decrypt(a,"inquiry-2")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->cipher.decrypt("invalid","inquiry-1")).isInstanceOf(RuntimeException.class);
    }
    @Test void missingRetentionOrKeyNeverEnablesIntake() {
        assertThat(new InquiryPolicy(true,0,"v1","notice","",false).ready()).isFalse();
        assertThat(new InquiryPolicy(true,30,"v1","notice",java.util.Base64.getEncoder().encodeToString(new byte[32]),false).ready()).isFalse();
    }
}
