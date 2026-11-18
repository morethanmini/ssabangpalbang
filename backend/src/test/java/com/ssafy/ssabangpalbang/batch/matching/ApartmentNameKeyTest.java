package com.ssafy.ssabangpalbang.batch.matching;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code Get-NameKey} 이식 규칙(docs/BATCH_INGEST.md 9.3)을 단계별로 확인한다.
 */
class ApartmentNameKeyTest {

    @ParameterizedTest(name = "[{index}] {0} / {1} → {2}")
    @CsvSource(delimiterString = "=>", value = {
            // 1. trim
            "'  개포자이  '               => 일원동 => 개포자이",
            // 2. 동 범위 표기 제거
            "한신101동~105동               => 잠원동 => 한신",
            "'한신 101 동 - 105 동'         => 잠원동 => 한신",
            "'우성101동,102동'              => 대치동 => 우성",
            "'한신(101동-105동)'            => 잠원동 => 한신",
            // 3. 괄호(반각·전각) 제거
            "래미안대치팰리스(1단지)        => 대치동 => 래미안대치팰리스",
            "'미아벽산（임대）'             => 번동 => 미아벽산",
            // 4. 공백 제거
            "'래미안 대치 팰리스'           => 대치동 => 래미안대치팰리스",
            // 5. 구두점 제거
            "e-편한세상                     => 상도동 => e편한세상",
            "래미안·힐스테이트              => 고덕동 => 래미안힐스테이트",
            "'S.K_뷰/파크'                  => 역삼동 => SK뷰파크",
            "'한양,현대'                    => 역삼동 => 한양현대",
            // 6. 끝의 아파트 제거
            "'래미안 대치팰리스 아파트'     => 대치동 => 래미안대치팰리스",
            "아파트타운                     => 역삼동 => 아파트타운",
            // 7. 차수·단지 표기
            "제3한양                        => 압구정동 => 3한양",
            "현대1차                        => 압구정동 => 현대1",
            "'현대 2 차'                    => 압구정동 => 현대2",
            "우성3단지                      => 대치동 => 우성3",
            "개포주공단지                   => 일원동 => 개포주공",
            // 8. 동 이름 접두 제거(더 길 때만)
            "역삼개나리                     => 역삼동 => 개나리",
            "역삼개나리푸르지오             => 역삼동 => 개나리푸르지오",
            "역삼                           => 역삼동 => 역삼",
            "개나리푸르지오                 => 역삼동 => 개나리푸르지오",
            "역삼개나리푸르지오             => 도곡동 => 역삼개나리푸르지오",
            "'대치 현대'                    => ' 대치동 ' => 현대",
    })
    void 정규화_규칙을_순서대로_적용한다(String name, String dongName, String expected) {
        assertThat(ApartmentNameKey.of(name, dongName)).isEqualTo(expected);
    }

    @Test
    void 정규화_예시의_두_이름은_같은_키다() {
        assertThat(ApartmentNameKey.of("래미안대치팰리스(1단지)", "대치동"))
                .isEqualTo(ApartmentNameKey.of("래미안 대치팰리스 아파트", "대치동"));
    }

    @Test
    void 이름이_없으면_빈_키_동이름이_없으면_접두를_떼지_않는다() {
        assertThat(ApartmentNameKey.of(null, "역삼동")).isEmpty();
        assertThat(ApartmentNameKey.of("   ", "역삼동")).isEmpty();
        assertThat(ApartmentNameKey.of("역삼개나리", null)).isEqualTo("역삼개나리");
        assertThat(ApartmentNameKey.of("역삼개나리", "  ")).isEqualTo("역삼개나리");
        assertThat(ApartmentNameKey.of("동아", "동")).isEqualTo("동아");
    }
}
