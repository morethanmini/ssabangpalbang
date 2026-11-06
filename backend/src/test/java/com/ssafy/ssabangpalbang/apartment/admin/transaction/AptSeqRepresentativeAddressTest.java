package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqRepresentativeAddress.Representative;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 미매칭 거리 추천 대표 주소 계산(지번 우선·최빈·사전순 동수·접두·동 번호 앞자리). 값은 모두 가짜다. */
class AptSeqRepresentativeAddressTest {

    @Test
    void 최빈_지번을_고르고_동수면_지번_사전순이다() {
        List<AptTradeItem> items = new ArrayList<>();
        items.addAll(repeat(380, item("11350", "10600", "중계동", "502-2", "동일로207길", "00017", "00000", "201", "1992")));
        items.addAll(repeat(380, item("11350", "10600", "중계동", "502-1", "동일로207길", "00017", "00000", "", "1992")));
        items.addAll(repeat(10, item("11350", "10600", "중계동", "503", "섬밭로", "00285", "00000", "1201동", "1993")));

        Representative representative = AptSeqRepresentativeAddress.of(items);

        assertThat(representative.jibunAddress()).isEqualTo("서울특별시 노원구 중계동 502-1");
        assertThat(representative.jibunCount()).isEqualTo(380);
        assertThat(representative.addressTotal()).isEqualTo(770);
        assertThat(representative.legalDongCode()).isEqualTo("1135010600");
        assertThat(representative.legalDongName()).isEqualTo("중계동");
        assertThat(representative.roadAddress()).isEqualTo("서울특별시 노원구 동일로207길 17");
        assertThat(representative.roadCount()).isEqualTo(760);
        assertThat(representative.buildYear()).isEqualTo("1992");
        assertThat(representative.numericDongCount()).isEqualTo(390);
        assertThat(representative.dongSeriesCount(2)).isEqualTo(380);
        assertThat(representative.dongSeriesCount(12)).isEqualTo(10);
        assertThat(representative.hasAddress()).isTrue();
    }

    @Test
    void 지번이_모두_비면_도로명과_그_원문의_법정동을_쓴다() {
        List<AptTradeItem> items = repeat(3, item("11350", "10600", "중계동", null, "동일로207길", "00017", "00000", "101", null));

        Representative representative = AptSeqRepresentativeAddress.of(items);

        assertThat(representative.jibunAddress()).isNull();
        assertThat(representative.jibunCount()).isNull();
        assertThat(representative.roadAddress()).isEqualTo("서울특별시 노원구 동일로207길 17");
        assertThat(representative.roadCount()).isEqualTo(3);
        assertThat(representative.legalDongCode()).isEqualTo("1135010600");
        assertThat(representative.buildYear()).isNull();
        assertThat(representative.hasAddress()).isTrue();
    }

    @Test
    void 서울_밖_시군구는_접두가_없다() {
        Representative representative = AptSeqRepresentativeAddress.of(
                List.of(item("41135", "10900", "정자동", "178-1", "정자일로", "00095", "00001", null, null))
        );

        assertThat(representative.jibunAddress()).isEqualTo("정자동 178-1");
        assertThat(representative.roadAddress()).isEqualTo("정자일로 95-1");
        assertThat(representative.legalDongCode()).isEqualTo("4113510900");
    }

    @Test
    void 지번_도로명이_모두_없거나_법정동이_10자리가_아니면_주소_없음이다() {
        Representative none = AptSeqRepresentativeAddress.of(
                List.of(item("11350", "10600", "중계동", null, null, null, null, null, null))
        );
        Representative badCode = AptSeqRepresentativeAddress.of(
                List.of(item("11350", "106", "중계동", "502-1", null, null, null, null, null))
        );
        Representative empty = AptSeqRepresentativeAddress.of(List.of());

        assertThat(none.hasAddress()).isFalse();
        assertThat(badCode.hasAddress()).isFalse();
        assertThat(badCode.legalDongCode()).isNull();
        assertThat(empty.hasAddress()).isFalse();
        assertThat(empty.addressTotal()).isZero();
    }

    @Test
    void 동_번호_앞자리() {
        assertThat(AptSeqRepresentativeAddress.dongSeries("101동")).isEqualTo(1);
        assertThat(AptSeqRepresentativeAddress.dongSeries(" 201 ")).isEqualTo(2);
        assertThat(AptSeqRepresentativeAddress.dongSeries("1201")).isEqualTo(12);
        assertThat(AptSeqRepresentativeAddress.dongSeries("가동")).isNull();
        assertThat(AptSeqRepresentativeAddress.dongSeries("")).isNull();
        assertThat(AptSeqRepresentativeAddress.dongSeries(null)).isNull();
        assertThat(AptSeqRepresentativeAddress.dongSeries("12")).isNull();
        assertThat(AptSeqRepresentativeAddress.dongSeries("A101")).isNull();
    }

    @Test
    void 대표_주소_비교는_지번_도로명_법정동이다() {
        Representative representative = AptSeqRepresentativeAddress.of(
                List.of(item("11350", "10600", "중계동", "502-1", "동일로207길", "00017", "00000", null, null))
        );

        assertThat(representative.sameAddress("서울특별시 노원구 중계동 502-1", "서울특별시 노원구 동일로207길 17", "1135010600"))
                .isTrue();
        assertThat(representative.sameAddress("서울특별시 노원구 중계동 502-2", "서울특별시 노원구 동일로207길 17", "1135010600"))
                .isFalse();
    }

    static AptTradeItem item(
            String sgg,
            String umd,
            String umdName,
            String jibun,
            String road,
            String main,
            String sub,
            String dong,
            String buildYear
    ) {
        return new AptTradeItem(
                "가짜단지", "11350-120", "2026", "9", "1", "100,000", "84.9", "3", null,
                road, main, sub, sgg, umd, dong, null, umdName, jibun, buildYear
        );
    }

    private static List<AptTradeItem> repeat(int count, AptTradeItem item) {
        List<AptTradeItem> items = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            items.add(item);
        }
        return items;
    }
}
