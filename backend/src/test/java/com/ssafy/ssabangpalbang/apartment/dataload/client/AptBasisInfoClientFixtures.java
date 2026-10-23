package com.ssafy.ssabangpalbang.apartment.dataload.client;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * K-apt 응답 픽스처({@code src/test/resources/batch/fixtures/kapt-*.json}) 로더. 값은 모두 가짜이고 서비스 키가 없다.
 */
public final class AptBasisInfoClientFixtures {

    private AptBasisInfoClientFixtures() {
    }

    public static String fixture(String name) {
        try {
            return new ClassPathResource("batch/fixtures/" + name).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
