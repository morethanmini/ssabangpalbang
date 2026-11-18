package com.ssafy.ssabangpalbang.apartment.admin.warning;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 원문 ↔ 아파트 차이 경고 계산(단위, 226 검수·207 결손 후보 공용): 원문 도로명·법정동 ↔ 아파트 주소, 건축연도 ↔ 준공연도(3년 이상),
 * 같은 도로명 키 후보 2개 이상. 경고는 표시일 뿐 확정이 아니다. 값은 모두 가짜다.
 */
class SourceWarningsTest {

    private static final long GAEPO_XI = 501;

    @Test
    void 개포자이르네_원문과_개포자이아파트는_주소와_연도_차이_경고가_난다() {
        AptTradeItem source = source("개포자이르네", "언주로7길", "00006", "10300", "2022");

        List<SourceWarning> warnings = SourceWarnings.of(
                GAEPO_XI, "서울특별시 강남구 개포로109길 69", "1168010300", "2004-06", source, List.of()
        );

        assertThat(warnings).containsExactly(SourceWarning.ADDRESS_MISMATCH, SourceWarning.BUILD_YEAR_GAP);
    }

    @Test
    void 도로명_키_후보에_그_아파트가_있고_연도_차이가_3년_미만이면_경고가_없다() {
        AptTradeItem source = source("개포자이", "개포로109길", "00069", "10300", "2006");

        assertThat(SourceWarnings.of(
                GAEPO_XI, "서울특별시 강남구 개포로109길 69", "1168010300", "2004-06", source, List.of(GAEPO_XI)
        )).isEmpty();
    }

    @Test
    void 법정동이_다르면_도로명이_맞아도_주소_차이다() {
        AptTradeItem source = source("개포자이", "개포로109길", "00069", "10600", null);

        assertThat(SourceWarnings.of(
                GAEPO_XI, "서울특별시 강남구 개포로109길 69", "1168010300", null, source, List.of(GAEPO_XI)
        )).containsExactly(SourceWarning.ADDRESS_MISMATCH);
    }

    @Test
    void 같은_도로명_키_후보가_둘_이상이면_경고하고_아파트_주소가_도로명이_아니면_도로명_차이는_보지_않는다() {
        AptTradeItem source = source("개포주공6단지", "개포로", "00311", "10300", null);

        assertThat(SourceWarnings.of(601, null, "1168010300", null, source, List.of(601L, 602L)))
                .containsExactly(SourceWarning.MULTIPLE_ROAD_CANDIDATES);
    }

    @Test
    void 원문이_없으면_경고를_계산하지_않는다() {
        assertThat(SourceWarnings.of(GAEPO_XI, "서울특별시 강남구 개포로109길 69", "1168010300", "2004-06", null, List.of()))
                .isEmpty();
    }

    @Test
    void 원문_도로명_표기는_선행_0을_떼고_부번_0은_생략한다() {
        assertThat(SourceWarnings.roadAddress(source("x", "언주로7길", "00006", "10300", null))).isEqualTo("언주로7길 6");
        assertThat(SourceWarnings.legalDongCode(source("x", null, null, "10300", null))).isEqualTo("1168010300");
    }

    private static AptTradeItem source(String aptNm, String roadNm, String bonbun, String umdCd, String buildYear) {
        return new AptTradeItem(
                aptNm, "11680-9001", "2023", "5", "2", "250,000", "84.97", "9", null, roadNm, bonbun, "00000",
                "11680", umdCd, null, null, "개포동", "1234", buildYear
        );
    }
}
