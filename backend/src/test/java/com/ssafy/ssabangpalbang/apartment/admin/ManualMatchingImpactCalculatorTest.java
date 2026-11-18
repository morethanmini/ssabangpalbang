package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.ManualMatchingImpactCalculator.MatchingKeys;
import com.ssafy.ssabangpalbang.apartment.admin.MatchingImpactRepository.StoredTransaction;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.MatchingImpactWarning;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 2026-10-26 결정 D1 매칭 영향 경고: 변경 전·후 스냅샷으로 저장 거래를 다시 매칭해 연결 아파트가 달라지는 거래를 센다(원문이 없으면 이
 * 단지의 해당 매칭 키 변경으로 센다). 카카오 약칭 주소도 같은 도로명 키다. 값은 모두 가짜다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManualMatchingImpactCalculatorTest {

    private static final String GANGNAM = "11680";
    private static final String GAEPO = "1168010300";
    private static final long SEVENTH = 7L;
    private static final long MANUAL = 100L;

    @Mock
    private MatchingImpactRepository repository;

    private ManualMatchingImpactCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new ManualMatchingImpactCalculator(repository);
        when(repository.findAbsorbedAliases(anyCollection())).thenReturn(List.of());
        when(repository.findMatchRules()).thenReturn(List.of());
    }

    @Test
    void 같은_도로명_단지를_새로_등록하면_원문_단지명이_같은_거래만_바뀔_수_있다고_센다() {
        when(repository.findApartments(anyCollection())).thenReturn(List.of(
                new ApartmentRow(SEVENTH, "개포주공7단지", "서울특별시 강남구 개포로 311", "개포동", GAEPO, GANGNAM)
        ));
        givenTransactions(
                new StoredTransaction(SEVENTH, "ROAD_ADDRESS", payload("개포주공6단지", "개포로", "00311")),
                new StoredTransaction(SEVENTH, "ROAD_ADDRESS", payload("개포주공7단지", "개포로", "00311")),
                new StoredTransaction(SEVENTH, "ROAD_ADDRESS", null)
        );

        MatchingImpactWarning warning = calculator.estimate(MANUAL, null, keys("개포주공6단지", "서울 강남구 개포로 311"));

        assertThat(warning).isNotNull();
        assertThat(warning.affectedTransactions()).isEqualTo(1);
        assertThat(warning.fromOtherApartments()).isEqualTo(1);
        assertThat(warning.fromThisApartment()).isZero();
        assertThat(warning.withoutSource()).as("다른 단지의 원문 없는 거래는 셀 수 없다").isZero();
    }

    @Test
    void 매칭_키가_그대로면_조회하지_않고_경고가_없다() {
        MatchingKeys before = keys("수동단지", "서울특별시 강남구 개포로 500");
        MatchingKeys after = keys("수동 단지 아파트", "서울 강남구 개포로 500");

        assertThat(calculator.estimate(MANUAL, before, after)).isNull();
        verifyNoInteractions(repository);
    }

    @Test
    void 도로명을_바꾸면_원문_없는_도로명_매칭_거래는_세고_이름_매칭_거래는_세지_않는다() {
        when(repository.findApartments(anyCollection())).thenReturn(List.of(
                new ApartmentRow(MANUAL, "수동단지", "서울특별시 강남구 개포로 501", "개포동", GAEPO, GANGNAM)
        ));
        givenTransactions(
                new StoredTransaction(MANUAL, "ROAD_ADDRESS", null),
                new StoredTransaction(MANUAL, "ROAD_ADDRESS", null),
                new StoredTransaction(MANUAL, "NAME", null),
                // 원문이 있으면 다시 매칭한다: 옛 도로명으로 온 거래는 새 주소에서는 이름으로 같은 단지에 남는다.
                new StoredTransaction(MANUAL, "ROAD_ADDRESS", payload("수동단지", "개포로", "00500"))
        );

        MatchingImpactWarning warning = calculator.estimate(
                MANUAL, keys("수동단지", "서울특별시 강남구 개포로 500"), keys("수동단지", "서울특별시 강남구 개포로 501")
        );

        assertThat(warning).isNotNull();
        assertThat(warning.affectedTransactions()).isEqualTo(2);
        assertThat(warning.fromThisApartment()).isEqualTo(2);
        assertThat(warning.withoutSource()).isEqualTo(2);
    }

    @Test
    void 이름을_바꾸면_이름으로_붙은_원문_거래가_떨어질_수_있다고_센다() {
        when(repository.findApartments(anyCollection())).thenReturn(List.of(
                new ApartmentRow(MANUAL, "새이름단지", "서울특별시 강남구 개포로 500", "개포동", GAEPO, GANGNAM)
        ));
        givenTransactions(new StoredTransaction(MANUAL, "NAME", payload("옛이름단지", null, null)));

        MatchingImpactWarning warning = calculator.estimate(
                MANUAL, keys("옛이름단지", "서울특별시 강남구 개포로 500"), keys("새이름단지", "서울특별시 강남구 개포로 500")
        );

        assertThat(warning).isNotNull();
        assertThat(warning.fromThisApartment()).isEqualTo(1);
        assertThat(warning.withoutSource()).isZero();
    }

    @SuppressWarnings("unchecked")
    private void givenTransactions(StoredTransaction... transactions) {
        doAnswer(invocation -> {
            Consumer<StoredTransaction> consumer = invocation.getArgument(1);
            for (StoredTransaction transaction : transactions) {
                consumer.accept(transaction);
            }
            return null;
        }).when(repository).forEachAutoMatchedTransaction(any(Collection.class), any(Consumer.class));
    }

    private static MatchingKeys keys(String name, String address) {
        return new MatchingKeys(name, address, "개포동", GAEPO, GANGNAM);
    }

    /** 개포동 원문 payload(160 결손 payload 형식, 매칭에 쓰는 필드만). 도로명이 null이면 넣지 않는다. */
    private static String payload(String aptNm, String roadNm, String bonbun) {
        StringBuilder json = new StringBuilder("{\"sggCd\":\"11680\",\"umdCd\":\"10300\",\"umdNm\":\"개포동\",\"aptSeq\":\"11680-1\",")
                .append("\"aptNm\":\"").append(aptNm).append("\"");
        if (roadNm != null) {
            json.append(",\"roadNm\":\"").append(roadNm).append("\",\"roadNmBonbun\":\"").append(bonbun)
                    .append("\",\"roadNmBubun\":\"00000\"");
        }
        return json.append("}").toString();
    }
}
