package com.ssafy.ssabangpalbang.batch.support;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApartmentAddressNormalizerTest {

    @Test
    void 괄호_참고항목과_공백_차이는_같은_주소로_본다() {
        assertThat(ApartmentAddressNormalizer.normalize("서울특별시  강남구 역삼로 314 (역삼동, 래미안)"))
                .isEqualTo("서울특별시 강남구 역삼로 314");
        assertThat(ApartmentAddressNormalizer.changed(
                "서울특별시 강남구 역삼로 314(역삼동)", " 서울특별시 강남구  역삼로 314 "
        )).isFalse();
    }

    @Test
    void 도로명이나_건물번호가_다르면_바뀐_주소다() {
        assertThat(ApartmentAddressNormalizer.changed(
                "서울특별시 강남구 역삼로 314", "서울특별시 강남구 역삼로 316"
        )).isTrue();
        assertThat(ApartmentAddressNormalizer.changed(null, "서울특별시 강남구 역삼로 316")).isTrue();
    }

    @Test
    void 새_주소가_없으면_기존_주소를_유지하므로_바뀌지_않은_것으로_본다() {
        assertThat(ApartmentAddressNormalizer.changed("서울특별시 강남구 역삼로 314", null)).isFalse();
        assertThat(ApartmentAddressNormalizer.changed("서울특별시 강남구 역삼로 314", "  ")).isFalse();
        assertThat(ApartmentAddressNormalizer.normalize("()")).isNull();
    }
}
