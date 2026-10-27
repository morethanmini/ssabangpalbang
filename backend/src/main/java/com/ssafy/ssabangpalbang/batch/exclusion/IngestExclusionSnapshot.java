package com.ssafy.ssabangpalbang.batch.exclusion;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 살아 있는 결손 제외 규칙의 불변 인덱스(S15P31F104-207). 정규 수집(160)은 JobExecution마다, 결손 재처리(161)는 실행마다
 * 한 번 만든다. 관리자 제외 규칙 변경은 적재 Job 실행 중에 하지 않으므로({@code IngestJobRunner#runExclusive}) Job 도중에
 * 스냅샷이 낡지 않는다.
 *
 * <p>판정 순서: 거래 키({@code gap_key}) → 단지+동 → 단지 전체. 어느 규칙이든 걸리면 제외이며, 먼저 걸린 규칙 id를 돌려준다.
 */
public final class IngestExclusionSnapshot {

    private static final IngestExclusionSnapshot EMPTY = new IngestExclusionSnapshot(Map.of(), Map.of());

    private final Map<String, Long> byGapKey;
    private final Map<ComplexKey, Long> byComplex;

    private IngestExclusionSnapshot(Map<String, Long> byGapKey, Map<ComplexKey, Long> byComplex) {
        this.byGapKey = byGapKey;
        this.byComplex = byComplex;
    }

    public static IngestExclusionSnapshot empty() {
        return EMPTY;
    }

    public static IngestExclusionSnapshot of(Collection<ActiveRule> rules) {
        Objects.requireNonNull(rules, "rules");
        Map<String, Long> gapKeys = new HashMap<>();
        Map<ComplexKey, Long> complexes = new HashMap<>();
        for (ActiveRule rule : rules) {
            IngestExclusionTarget target = rule.target();
            if (target.scope() == IngestExclusionScope.TRANSACTION) {
                gapKeys.merge(target.gapKey(), rule.id(), Math::min);
            } else {
                complexes.merge(new ComplexKey(target.aptSeq(), target.aptDong()), rule.id(), Math::min);
            }
        }
        return new IngestExclusionSnapshot(Map.copyOf(gapKeys), Map.copyOf(complexes));
    }

    /** 거래 키 규칙만 본다. 없으면 null. */
    public Long matchGapKey(String gapKey) {
        return gapKey == null ? null : byGapKey.get(gapKey);
    }

    /**
     * @param gapKey  거래의 dedup_key 또는 {@code RAW:} 키
     * @param aptSeq  원문 aptSeq(없으면 null·빈 값)
     * @param aptDong 원문 aptDong(없으면 null·빈 값)
     * @return 걸린 규칙 id. 제외 대상이 아니면 null
     */
    public Long match(String gapKey, String aptSeq, String aptDong) {
        Long byKey = matchGapKey(gapKey);
        if (byKey != null) {
            return byKey;
        }
        String seq = trim(aptSeq);
        if (seq.isEmpty() || byComplex.isEmpty()) {
            return null;
        }
        String dong = trim(aptDong);
        if (!dong.isEmpty()) {
            Long byDong = byComplex.get(new ComplexKey(seq, dong));
            if (byDong != null) {
                return byDong;
            }
        }
        return byComplex.get(new ComplexKey(seq, ""));
    }

    public int size() {
        return byGapKey.size() + byComplex.size();
    }

    public boolean isEmpty() {
        return byGapKey.isEmpty() && byComplex.isEmpty();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /** 살아 있는 규칙 1건. */
    public record ActiveRule(long id, IngestExclusionTarget target) {

        public ActiveRule {
            Objects.requireNonNull(target, "target");
        }
    }

    private record ComplexKey(String aptSeq, String aptDong) {
    }
}
