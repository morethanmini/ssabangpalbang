package com.ssafy.ssabangpalbang.media.deidentification;

import com.ssafy.ssabangpalbang.media.deidentification.config.DeidentificationProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeidentificationPropertiesTest {

    @Test
    void 켜려면_충분히_긴_토큰이_필요하다() {
        assertThatThrownBy(() -> new DeidentificationProperties(
                true, "short", Duration.ofMinutes(10), 3
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 꺼져_있으면_토큰_없이도_뜬다() {
        assertThat(new DeidentificationProperties(false, "", Duration.ofMinutes(10), 3).enabled())
                .isFalse();
    }

    @Test
    void 임대_시간과_시도_횟수는_최소값이_있다() {
        assertThatThrownBy(() -> new DeidentificationProperties(
                false, "", Duration.ofSeconds(10), 3
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeidentificationProperties(
                false, "", Duration.ofMinutes(10), 0
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 문자열로_찍어도_토큰이_보이지_않는다() {
        String token = "x".repeat(40);

        assertThat(new DeidentificationProperties(true, token, Duration.ofMinutes(10), 3).toString())
                .doesNotContain(token)
                .contains("[REDACTED]");
    }
}
