package com.ssafy.ssabangpalbang.batch.exclusion;

import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot.ActiveRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** S15P31F104-207 제외 규칙 판정 순서(거래 키 → 단지+동 → 단지 전체)와 대상 정규화. DB 불필요. */
class IngestExclusionSnapshotTest {

    private final IngestExclusionSnapshot snapshot = IngestExclusionSnapshot.of(List.of(
            new ActiveRule(1L, IngestExclusionTarget.transaction("X|2026-09-15|84.96|12|101")),
            new ActiveRule(2L, IngestExclusionTarget.complex("Y", "")),
            new ActiveRule(3L, IngestExclusionTarget.complex("Z", "102")),
            new ActiveRule(4L, IngestExclusionTarget.complex(" Y ", " 101 "))
    ));

    @Test
    void 거래_키가_같으면_그_규칙이다() {
        assertThat(snapshot.match("X|2026-09-15|84.96|12|101", "X", "101")).isEqualTo(1L);
        assertThat(snapshot.match("X|2026-09-15|84.96|13|101", "X", "101")).isNull();
    }

    @Test
    void 동_규칙이_단지_전체_규칙보다_먼저다() {
        assertThat(snapshot.match("k", "Y", "101")).isEqualTo(4L);
        assertThat(snapshot.match("k", " Y ", "102")).isEqualTo(2L);
        assertThat(snapshot.match("k", "Y", null)).isEqualTo(2L);
    }

    @Test
    void 동_규칙만_있는_단지는_그_동만_뺀다() {
        assertThat(snapshot.match("k", "Z", "102")).isEqualTo(3L);
        assertThat(snapshot.match("k", "Z", "101")).isNull();
        assertThat(snapshot.match("k", "Z", "")).isNull();
    }

    @Test
    void aptSeq가_없으면_거래_키_규칙만_본다() {
        assertThat(snapshot.match("k", null, "101")).isNull();
        assertThat(snapshot.matchGapKey("X|2026-09-15|84.96|12|101")).isEqualTo(1L);
        assertThat(IngestExclusionSnapshot.empty().match("X|2026-09-15|84.96|12|101", "Y", "")).isNull();
    }

    @Test
    void 대상은_범위에_맞는_값만_남기고_빈_키는_거부한다() {
        assertThat(new IngestExclusionTarget(IngestExclusionScope.TRANSACTION, " k ", "Y", "1"))
                .isEqualTo(IngestExclusionTarget.transaction("k"));
        assertThat(IngestExclusionTarget.complex("Y", null).aptDong()).isEmpty();
        assertThatThrownBy(() -> IngestExclusionTarget.complex(" ", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IngestExclusionTarget.transaction(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}
