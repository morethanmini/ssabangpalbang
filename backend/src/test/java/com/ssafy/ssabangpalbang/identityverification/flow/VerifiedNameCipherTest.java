package com.ssafy.ssabangpalbang.identityverification.flow;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class VerifiedNameCipherTest {
    private static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String SECOND = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";
    private static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Test void encryptsWithRandomNonceAndBindsCiphertextToRequestAndMember() {
        var cipher = new VerifiedNameCipher(Map.of("old", KEY), "old");
        String first = cipher.encrypt(ID, 7, "테스트사용자");
        assertThat(first).doesNotContain("테스트사용자", KEY);
        assertThat(cipher.encrypt(ID, 7, "테스트사용자")).isNotEqualTo(first);
        assertThat(cipher.decrypt(ID, 7, first)).isEqualTo("테스트사용자");
        assertThatThrownBy(() -> cipher.decrypt(ID, 8, first)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(UUID.randomUUID(), 7, first)).isInstanceOf(IllegalStateException.class);
        String[] pieces = first.split(":");
        byte[] bytes = Base64.getDecoder().decode(pieces[2]); bytes[bytes.length - 1] ^= 1;
        String corrupted = pieces[0] + ":" + pieces[1] + ":" + Base64.getEncoder().encodeToString(bytes);
        assertThatThrownBy(() -> cipher.decrypt(ID, 7, corrupted)).isInstanceOf(IllegalStateException.class)
                .hasNoCause().hasMessageNotContaining(first).hasMessageNotContaining("테스트사용자").hasMessageNotContaining(KEY);
    }

    @Test void keyRotationReadsPreviousKeyButWritesWithCurrentKey() {
        String old = new VerifiedNameCipher(Map.of("old", KEY), "old").encrypt(ID, 7, "테스트사용자");
        var rotated = new VerifiedNameCipher(Map.of("old", KEY, "new", SECOND), "new");
        assertThat(rotated.decrypt(ID, 7, old)).isEqualTo("테스트사용자");
        assertThat(rotated.encrypt(ID, 7, "테스트사용자")).startsWith("v1:new:");
        assertThatThrownBy(() -> new VerifiedNameCipher(Map.of("new", SECOND), "new").decrypt(ID, 7, old))
                .isInstanceOf(IllegalStateException.class).hasNoCause();
        assertThat(rotated.toString()).doesNotContain(KEY, SECOND);
    }

    @Test void invalidKeysOrUnsafeNamesCannotReachCiphertextStorage() {
        assertThatThrownBy(() -> new VerifiedNameCipher(Map.of("old", "not-base64-secret"), "old"))
                .isInstanceOf(IllegalArgumentException.class).hasNoCause().hasMessageNotContaining("not-base64-secret");
        var cipher = new VerifiedNameCipher(Map.of("old", KEY), "old");
        for (String value : List.of("", " ", "name\nlog", "x".repeat(101)))
            assertThatThrownBy(() -> cipher.encrypt(ID, 7, value)).isInstanceOf(IllegalArgumentException.class);
    }
}
