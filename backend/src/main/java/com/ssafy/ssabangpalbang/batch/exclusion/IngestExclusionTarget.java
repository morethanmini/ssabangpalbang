package com.ssafy.ssabangpalbang.batch.exclusion;

import java.util.Objects;

/**
 * 제외 규칙 대상. {@link IngestExclusionScope#TRANSACTION}이면 {@code gapKey}만, {@link IngestExclusionScope#COMPLEX}면
 * {@code aptSeq}·{@code aptDong}만 값이 있다(V71 {@code ck_ingest_exclusion_rule_target}). 키는 앞뒤 공백을 제거한 값이다.
 *
 * @param aptDong 단지 범위에서 빈 문자열이면 단지 전체
 */
public record IngestExclusionTarget(IngestExclusionScope scope, String gapKey, String aptSeq, String aptDong) {

    public IngestExclusionTarget {
        Objects.requireNonNull(scope, "scope");
        if (scope == IngestExclusionScope.TRANSACTION) {
            gapKey = Objects.requireNonNull(gapKey, "gapKey").trim();
            if (gapKey.isEmpty()) {
                throw new IllegalArgumentException("gapKey가 비어 있습니다.");
            }
            aptSeq = null;
            aptDong = null;
        } else {
            aptSeq = Objects.requireNonNull(aptSeq, "aptSeq").trim();
            if (aptSeq.isEmpty()) {
                throw new IllegalArgumentException("aptSeq가 비어 있습니다.");
            }
            aptDong = aptDong == null ? "" : aptDong.trim();
            gapKey = null;
        }
    }

    public static IngestExclusionTarget transaction(String gapKey) {
        return new IngestExclusionTarget(IngestExclusionScope.TRANSACTION, gapKey, null, null);
    }

    public static IngestExclusionTarget complex(String aptSeq, String aptDong) {
        return new IngestExclusionTarget(IngestExclusionScope.COMPLEX, null, aptSeq, aptDong);
    }
}
